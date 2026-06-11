package com.writerhub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.writerhub.dto.request.TranslationRequest;
import com.writerhub.dto.response.TranslationResponse;
import com.writerhub.exception.BusinessException;
import com.writerhub.security.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class TranslationService {

    private static final Logger log = LoggerFactory.getLogger(TranslationService.class);

    private static final Set<String> SUPPORTED_LANGUAGES = Set.of(
            "zh", "en", "ja", "ko", "fr", "de", "es", "ru", "pt", "it",
            "ar", "th", "vi", "id", "ms", "hi", "bn", "tr", "nl", "pl"
    );

    private static final Map<String, String> LANGUAGE_NAMES = Map.ofEntries(
            Map.entry("zh", "中文"), Map.entry("en", "英语"), Map.entry("ja", "日语"),
            Map.entry("ko", "韩语"), Map.entry("fr", "法语"), Map.entry("de", "德语"),
            Map.entry("es", "西班牙语"), Map.entry("ru", "俄语"), Map.entry("pt", "葡萄牙语"),
            Map.entry("it", "意大利语"), Map.entry("ar", "阿拉伯语"), Map.entry("th", "泰语"),
            Map.entry("vi", "越南语"), Map.entry("id", "印尼语"), Map.entry("ms", "马来语"),
            Map.entry("hi", "印地语"), Map.entry("bn", "孟加拉语"), Map.entry("tr", "土耳其语"),
            Map.entry("nl", "荷兰语"), Map.entry("pl", "波兰语")
    );

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final ExecutorService executorService = Executors.newCachedThreadPool();

    public TranslationService(RestTemplate restTemplate, ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    public TranslationResponse translate(TranslationRequest request) {
        validateTranslationRequest(request);

        String prompt = buildTranslationPrompt(request.getText(), request.getSourceLang(), request.getTargetLang());
        String model = resolveModel(request.getModel());

        try {
            String translatedText = callTranslationApi(prompt, model, request.getApiKey(), request.getBaseUrl());
            return TranslationResponse.builder()
                    .translatedText(translatedText)
                    .sourceLang(request.getSourceLang())
                    .targetLang(request.getTargetLang())
                    .model(model)
                    .build();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("翻译服务调用失败", e);
            throw new BusinessException("翻译服务暂时不可用，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public SseEmitter translateStream(TranslationRequest request) {
        validateTranslationRequest(request);

        String prompt = buildTranslationPrompt(request.getText(), request.getSourceLang(), request.getTargetLang());
        String model = resolveModel(request.getModel());

        SseEmitter emitter = new SseEmitter(300_000L);

        executorService.execute(() -> {
            try {
                streamTranslationApi(prompt, model, request.getApiKey(), request.getBaseUrl(), emitter);
                emitter.complete();
            } catch (BusinessException e) {
                try {
                    emitter.send(SseEmitter.event().name("error").data(e.getMessage()));
                } catch (IOException ignored) {}
                emitter.completeWithError(e);
            } catch (Exception e) {
                log.error("流式翻译服务调用失败", e);
                try {
                    emitter.send(SseEmitter.event().name("error").data("翻译服务暂时不可用"));
                } catch (IOException ignored) {}
                emitter.completeWithError(e);
            }
        });

        emitter.onTimeout(() -> log.warn("SSE连接超时"));
        emitter.onError(e -> log.warn("SSE连接错误", e));

        return emitter;
    }

    public List<Map<String, String>> getSupportedLanguages() {
        List<Map<String, String>> languages = new ArrayList<>();
        for (Map.Entry<String, String> entry : LANGUAGE_NAMES.entrySet()) {
            languages.add(Map.of("code", entry.getKey(), "name", entry.getValue()));
        }
        languages.sort(Comparator.comparing(m -> m.get("name")));
        return languages;
    }

    private void validateTranslationRequest(TranslationRequest request) {
        if (request.getText() == null || request.getText().isBlank()) {
            throw new BusinessException("翻译文本不能为空", HttpStatus.BAD_REQUEST);
        }
        if (request.getText().length() > 5000) {
            throw new BusinessException("翻译文本不能超过5000字符", HttpStatus.BAD_REQUEST);
        }
        if (!"auto".equals(request.getSourceLang()) && !SUPPORTED_LANGUAGES.contains(request.getSourceLang())) {
            throw new BusinessException("不支持源语言：" + request.getSourceLang(), HttpStatus.BAD_REQUEST);
        }
        if (!SUPPORTED_LANGUAGES.contains(request.getTargetLang())) {
            throw new BusinessException("不支持目标语言：" + request.getTargetLang(), HttpStatus.BAD_REQUEST);
        }
    }

    private String buildTranslationPrompt(String text, String sourceLang, String targetLang) {
        String sourceName = "auto".equals(sourceLang) ? "自动检测" : LANGUAGE_NAMES.getOrDefault(sourceLang, sourceLang);
        String targetName = LANGUAGE_NAMES.getOrDefault(targetLang, targetLang);

        return String.format(
                "你是一个专业的翻译引擎。请将以下文本从%s翻译为%s。只输出翻译结果，不要添加任何解释或注释。\n\n%s",
                sourceName, targetName, text
        );
    }

    private String resolveModel(String requestedModel) {
        if (requestedModel == null || "default".equals(requestedModel)) {
            return "gpt-3.5-turbo";
        }
        return requestedModel;
    }

    private String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim().replaceAll("/+$", "");
        if (url.matches(".*/v\\d+$")) {
            return url;
        }
        return url + "/v1";
    }

    private String callTranslationApi(String prompt, String model, String apiKey, String baseUrl) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> requestBody = Map.of(
                "model", model,
                "messages", List.of(Map.of("role", "user", "content", prompt)),
                "temperature", 0.3
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);
        String url = normalizeBaseUrl(baseUrl) + "/chat/completions";

        ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);

        if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
            try {
                JsonNode root = objectMapper.readTree(response.getBody());
                return root.path("choices").path(0).path("message").path("content").asText().trim();
            } catch (Exception e) {
                log.error("解析翻译API响应失败", e);
                throw new BusinessException("翻译服务响应解析失败", HttpStatus.INTERNAL_SERVER_ERROR);
            }
        }

        throw new BusinessException("翻译服务调用失败", HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private void streamTranslationApi(String prompt, String model, String apiKey, String baseUrl, SseEmitter emitter) throws IOException {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> requestBody = Map.of(
                "model", model,
                "messages", List.of(Map.of("role", "user", "content", prompt)),
                "temperature", 0.3,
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
            } else {
                throw new BusinessException("翻译服务调用失败", HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("流式翻译API调用异常", e);
            throw new BusinessException("翻译服务暂时不可用", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
}
