package com.writerhub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.writerhub.dto.request.AssistantChatRequest;
import com.writerhub.dto.request.AssistantRequest;
import com.writerhub.dto.response.AssistantResponse;
import com.writerhub.dto.response.ChatMessageResponse;
import com.writerhub.entity.ChatMessage;
import com.writerhub.exception.BusinessException;
import com.writerhub.repository.ChatMessageRepository;
import com.writerhub.security.UserContext;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private static final Set<String> SUPPORTED_MODELS = Set.of(
            "default", "gpt-3.5-turbo", "gpt-4", "gpt-4o", "gpt-4o-mini"
    );

    private static final int MAX_CONTEXT_MESSAGES = 20;

    private static final String DEFAULT_SYSTEM_PROMPT = "你是一个智能写作助手，帮助用户解决写作相关的问题。";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final ChatMessageRepository chatMessageRepository;
    private final ExecutorService executorService = Executors.newCachedThreadPool();

    public AssistantService(RestTemplate restTemplate, ObjectMapper objectMapper,
                            ChatMessageRepository chatMessageRepository) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.chatMessageRepository = chatMessageRepository;
    }

    public AssistantResponse ask(AssistantRequest request) {
        String userId = getCurrentUserId();
        String model = resolveModel(request.getModel());

        List<Map<String, String>> contextMessages = buildContextMessages(userId, request);

        try {
            String answer = callAssistantApi(contextMessages, model, request.getApiKey(), request.getBaseUrl());

            saveChatMessage(userId, "user", request.getQuestion(), request.getDocumentId(), model);
            saveChatMessage(userId, "assistant", answer, request.getDocumentId(), model);

            return AssistantResponse.builder()
                    .answer(answer)
                    .model(model)
                    .build();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("AI助手调用失败", e);
            throw new BusinessException("AI助手服务暂时不可用，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public SseEmitter askStream(AssistantRequest request) {
        String userId = getCurrentUserId();
        String model = resolveModel(request.getModel());

        List<Map<String, String>> contextMessages = buildContextMessages(userId, request);

        SseEmitter emitter = new SseEmitter(300_000L);

        executorService.execute(() -> {
            try {
                String fullAnswer = streamAssistantApi(contextMessages, model, request.getApiKey(), request.getBaseUrl(), emitter);

                saveChatMessage(userId, "user", request.getQuestion(), request.getDocumentId(), model);
                saveChatMessage(userId, "assistant", fullAnswer, request.getDocumentId(), model);

                emitter.complete();
            } catch (BusinessException e) {
                try {
                    emitter.send(SseEmitter.event().name("error").data(e.getMessage()));
                } catch (IOException ignored) {}
                emitter.completeWithError(e);
            } catch (Exception e) {
                log.error("流式AI助手调用失败", e);
                try {
                    emitter.send(SseEmitter.event().name("error").data("AI助手服务暂时不可用"));
                } catch (IOException ignored) {}
                emitter.completeWithError(e);
            }
        });

        emitter.onTimeout(() -> log.warn("SSE连接超时"));
        emitter.onError(e -> log.warn("SSE连接错误", e));

        return emitter;
    }

    public List<Map<String, String>> getSupportedModels() {
        return SUPPORTED_MODELS.stream()
                .map(m -> Map.of("id", m, "name", getModelDisplayName(m)))
                .collect(Collectors.toList());
    }

    private String getCurrentUserId() {
        String userId = UserContext.getUserId();
        if (userId == null) {
            throw new BusinessException("未登录", HttpStatus.UNAUTHORIZED);
        }
        return userId;
    }

    private String resolveModel(String requestedModel) {
        if (requestedModel == null || "default".equals(requestedModel)) {
            return "gpt-3.5-turbo";
        }
        if (!SUPPORTED_MODELS.contains(requestedModel)) {
            throw new BusinessException("不支持的模型：" + requestedModel, HttpStatus.BAD_REQUEST);
        }
        return requestedModel;
    }

    private String getModelDisplayName(String modelId) {
        return switch (modelId) {
            case "default" -> "默认模型";
            case "gpt-3.5-turbo" -> "GPT-3.5 Turbo";
            case "gpt-4" -> "GPT-4";
            case "gpt-4o" -> "GPT-4o";
            case "gpt-4o-mini" -> "GPT-4o Mini";
            default -> modelId;
        };
    }

    private List<Map<String, String>> buildContextMessages(String userId, AssistantRequest request) {
        List<Map<String, String>> messages = new ArrayList<>();

        String sysPrompt = (request.getSystemPrompt() != null && !request.getSystemPrompt().isBlank())
                ? request.getSystemPrompt() : DEFAULT_SYSTEM_PROMPT;
        messages.add(Map.of("role", "system", "content", sysPrompt));

        List<ChatMessage> history;
        if (request.getDocumentId() != null && !request.getDocumentId().isBlank()) {
            history = chatMessageRepository.findByUserIdAndDocumentIdOrderByCreatedAtAsc(userId, request.getDocumentId());
        } else {
            history = chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc(userId);
        }

        int start = Math.max(0, history.size() - MAX_CONTEXT_MESSAGES);
        for (int i = start; i < history.size(); i++) {
            ChatMessage msg = history.get(i);
            messages.add(Map.of("role", msg.getRole(), "content", msg.getContent()));
        }

        if (request.getContext() != null && !request.getContext().isBlank()) {
            messages.add(Map.of("role", "system", "content", "参考资料：\n" + request.getContext()));
        }

        messages.add(Map.of("role", "user", "content", request.getQuestion()));

        return messages;
    }

    private void saveChatMessage(String userId, String role, String content, String documentId, String model) {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID().toString().replace("-", ""))
                .userId(userId)
                .role(role)
                .content(content)
                .documentId(documentId)
                .model(model)
                .build();
        chatMessageRepository.save(message);
    }

    private String callAssistantApi(List<Map<String, String>> messages, String model, String apiKey, String baseUrl) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> requestBody = Map.of(
                "model", model,
                "messages", messages,
                "temperature", 0.7
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);
        String url = normalizeBaseUrl(baseUrl) + "/chat/completions";

        ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);

        if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
            try {
                JsonNode root = objectMapper.readTree(response.getBody());
                return root.path("choices").path(0).path("message").path("content").asText().trim();
            } catch (Exception e) {
                log.error("解析AI助手API响应失败", e);
                throw new BusinessException("AI助手服务响应解析失败", HttpStatus.INTERNAL_SERVER_ERROR);
            }
        }

        throw new BusinessException("AI助手服务调用失败", HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private String streamAssistantApi(List<Map<String, String>> messages, String model, String apiKey, String baseUrl, SseEmitter emitter) throws IOException {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> requestBody = Map.of(
                "model", model,
                "messages", messages,
                "temperature", 0.7,
                "stream", true
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);
        String url = normalizeBaseUrl(baseUrl) + "/chat/completions";

        try {
            ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                String[] lines = response.getBody().split("\n");
                StringBuilder fullContent = new StringBuilder();

                for (String line : lines) {
                    if (line.startsWith("data: ") && !line.contains("[DONE]")) {
                        String jsonStr = line.substring(6).trim();
                        if (jsonStr.isEmpty()) continue;

                        try {
                            JsonNode chunk = objectMapper.readTree(jsonStr);
                            String content = chunk.path("choices").path(0).path("delta").path("content").asText("");
                            if (!content.isEmpty()) {
                                fullContent.append(content);
                                emitter.send(SseEmitter.event().name("message").data(content));
                            }
                        } catch (Exception e) {
                            log.debug("解析SSE数据块失败: {}", jsonStr);
                        }
                    }
                }

                emitter.send(SseEmitter.event().name("done").data(fullContent.toString()));
                return fullContent.toString();
            } else {
                throw new BusinessException("AI助手服务调用失败", HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("流式AI助手API调用异常", e);
            throw new BusinessException("AI助手服务暂时不可用", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public void chat(AssistantChatRequest request, HttpServletResponse response) throws IOException {
        response.setContentType("text/event-stream");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");

        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("model", request.getModel());
        requestBody.put("messages", request.getMessages());
        requestBody.put("temperature", 0.7);
        requestBody.put("stream", true);

        String url = normalizeBaseUrl(request.getBaseUrl()) + "/chat/completions";
        String jsonBody = objectMapper.writeValueAsString(requestBody);

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + request.getApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        try {
            HttpResponse<InputStream> httpResponse = client.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());

            if (httpResponse.statusCode() >= 400) {
                response.setStatus(httpResponse.statusCode());
                try (InputStream errorStream = httpResponse.body();
                     OutputStream os = response.getOutputStream()) {
                    if (errorStream != null) {
                        errorStream.transferTo(os);
                        os.flush();
                    }
                }
                return;
            }

            try (InputStream inputStream = httpResponse.body();
                 OutputStream outputStream = response.getOutputStream()) {
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, bytesRead);
                    outputStream.flush();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("流式请求被中断", e);
        }
    }

    private String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim().replaceAll("/+$", "");
        if (url.matches(".*/v\\d+$")) {
            return url;
        }
        return url + "/v1";
    }
}
