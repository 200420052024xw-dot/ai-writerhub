package com.writerhub.controller;

import com.writerhub.exception.BusinessException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@RestController
public class TranslateController {

    private final RestTemplate restTemplate;

    public TranslateController(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    @PostMapping("/translate/extract-terms")
    public ResponseEntity<Map<String, Object>> extractTerms(@RequestBody Map<String, Object> body) {
        String sourceText = (String) body.get("source_text");
        String direction = (String) body.get("direction");
        @SuppressWarnings("unchecked")
        Map<String, Object> aiConfig = (Map<String, Object>) body.get("ai_config");

        String apiKey = (String) aiConfig.get("api_key");
        String baseUrl = (String) aiConfig.get("base_url");
        String model = (String) aiConfig.get("model");

        String systemPrompt = "你是一个术语提取助手。从给定文本中提取专业术语，并给出翻译。" +
                "返回JSON格式：{\"terms\": [{\"source\": \"原文术语\", \"target\": \"译文术语\"}]}。只返回JSON。";

        String langHint = "en-zh".equals(direction) ? "从英文翻译为中文" : "从中文翻译为英文";
        String userMessage = "翻译方向：" + langHint + "\n\n文本：\n" + sourceText;

        String result = callAi(apiKey, baseUrl, model, systemPrompt, userMessage);
        String jsonStr = extractJson(result);

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = new com.fasterxml.jackson.databind.ObjectMapper().readValue(jsonStr, Map.class);
            return ResponseEntity.ok(parsed);
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("terms", List.of()));
        }
    }

    @GetMapping("/translation-jobs")
    public ResponseEntity<List<Map<String, Object>>> getActiveJobs() {
        // Stub — no active jobs
        return ResponseEntity.ok(List.of());
    }

    private String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim().replaceAll("/+$", "");
        if (url.matches(".*/v\\d+$")) {
            return url;
        }
        return url + "/v1";
    }

    private String callAi(String apiKey, String baseUrl, String model, String systemPrompt, String userMessage) {
        String url = normalizeBaseUrl(baseUrl) + "/chat/completions";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", model);
        requestBody.put("temperature", 0.3);
        requestBody.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userMessage)
        ));

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.POST, request, Map.class);
            Map<String, Object> responseBody = response.getBody();
            if (responseBody == null || !responseBody.containsKey("choices")) {
                throw new BusinessException("AI 返回格式异常", HttpStatus.BAD_GATEWAY);
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> choices = (List<Map<String, Object>>) responseBody.get("choices");
            if (choices.isEmpty()) throw new BusinessException("AI 返回空结果", HttpStatus.BAD_GATEWAY);
            @SuppressWarnings("unchecked")
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            return (String) message.get("content");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("AI 服务调用失败: " + e.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    private String extractJson(String text) {
        text = text.trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) return text.substring(start, end + 1);
        start = text.indexOf('[');
        end = text.lastIndexOf(']');
        if (start >= 0 && end > start) return text.substring(start, end + 1);
        return text;
    }
}
