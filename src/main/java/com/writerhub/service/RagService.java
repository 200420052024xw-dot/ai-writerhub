package com.writerhub.service;

import com.writerhub.exception.BusinessException;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class RagService {

    private final RestTemplate restTemplate;
    private final ExecutorService executor = Executors.newCachedThreadPool();

    public RagService(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    @SuppressWarnings("unchecked")
    public void queryStream(Map<String, Object> body, SseEmitter emitter) {
        String question = (String) body.get("question");
        List<String> documentIds = (List<String>) body.get("document_ids");
        Map<String, Object> ragConfig = (Map<String, Object>) body.get("rag_config");
        Map<String, Object> chatConfig = (Map<String, Object>) body.get("chat_config");

        String apiKey = (String) chatConfig.get("api_key");
        String baseUrl = (String) chatConfig.get("base_url");
        String model = (String) chatConfig.get("model");

        try {
            // For now, send retrieval event with empty results (RAG indexing not implemented yet)
            Map<String, Object> retrievalEvent = Map.of("type", "retrieval", "results", List.of());
            emitter.send(SseEmitter.event().name("message").data(retrievalEvent));

            // Call AI with the question
            String systemPrompt = "你是一个智能写作助手，根据用户的问题提供有帮助的回答。";

            String url = normalizeBaseUrl(baseUrl) + "/chat/completions";

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(apiKey);

            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("model", model);
            requestBody.put("temperature", 0.7);
            requestBody.put("stream", true);
            requestBody.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", question)
            ));

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

            // Use RestTemplate with streaming
            ResponseEntity<org.springframework.core.io.Resource> response = restTemplate.exchange(
                    url, HttpMethod.POST, request, org.springframework.core.io.Resource.class);

            org.springframework.core.io.Resource resource = response.getBody();
            if (resource == null) {
                throw new BusinessException("AI 返回为空", HttpStatus.BAD_GATEWAY);
            }

            StringBuilder fullContent = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data: ")) continue;
                    String data = line.substring(6).trim();
                    if ("[DONE]".equals(data)) break;

                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        Map<String, Object> chunk = mapper.readValue(data, Map.class);
                        List<Map<String, Object>> choices = (List<Map<String, Object>>) chunk.get("choices");
                        if (choices != null && !choices.isEmpty()) {
                            Map<String, Object> delta = (Map<String, Object>) choices.get(0).get("delta");
                            if (delta != null && delta.containsKey("content")) {
                                String content = (String) delta.get("content");
                                if (content != null) {
                                    fullContent.append(content);
                                    Map<String, Object> chunkEvent = Map.of("type", "chunk", "content", content);
                                    emitter.send(SseEmitter.event().name("message").data(chunkEvent));
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            // Send complete event
            Map<String, Object> completeEvent = Map.of("type", "complete");
            emitter.send(SseEmitter.event().name("message").data(completeEvent));
            emitter.complete();

        } catch (Exception e) {
            emitter.completeWithError(e);
        }
    }

    private String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim().replaceAll("/+$", "");
        if (!url.endsWith("/v1")) {
            url = url + "/v1";
        }
        return url;
    }
}
