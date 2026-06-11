package com.writerhub.service;

import com.writerhub.exception.BusinessException;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Service
public class FormatService {

    private final RestTemplate restTemplate;

    public FormatService(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    public Map<String, Object> parseFormatPrompt(String apiKey, String baseUrl, String model, String prompt,
                                                  Map<String, Object> currentConfig) {
        String systemPrompt = "你是一个文档格式解析助手。根据用户的自然语言描述，输出JSON格式的排版配置。" +
                "返回的JSON对象包含以下字段（保留当前配置中已有值的字段，只修改用户提到的部分）：\n" +
                "bodyFont, bodyFontSize, bodyBold, lineHeight, indent, align, " +
                "titleFont, titleFontSize, titleBold, " +
                "h1Font, h1FontSize, h1Bold, h2Font, h2FontSize, h2Bold, h3Font, h3FontSize, h3Bold, " +
                "paperSize, orientation, margin, header, footer, extraRequirements\n" +
                "只返回JSON，不要其他文字。";

        String userMessage = "当前配置：" + toJson(currentConfig) + "\n\n用户要求：" + prompt;

        String result = callAi(apiKey, baseUrl, model, systemPrompt, userMessage, 0.3);
        String jsonStr = extractJson(result);

        @SuppressWarnings("unchecked")
        Map<String, Object> config = parseJson(jsonStr);
        return config;
    }

    public Map<String, Object> organizeParagraphs(String apiKey, String baseUrl, String model,
                                                   List<Map<String, Object>> paragraphs,
                                                   Map<String, Object> config) {
        String systemPrompt = "你是一个文档排版整理助手。根据给定的段落列表和排版配置，整理段落结构。" +
                "返回JSON对象：{\"paragraphs\": [{\"paragraph_id\": \"...\", \"type\": \"title|heading|paragraph|list|table\", \"level\": 0-4, \"content\": \"...\"}]}";

        String userMessage = "排版配置：" + toJson(config) + "\n\n段落列表：" + toJson(paragraphs);

        String result = callAi(apiKey, baseUrl, model, systemPrompt, userMessage, 0.3);
        String jsonStr = extractJson(result);

        @SuppressWarnings("unchecked")
        Map<String, Object> parsed = parseJson(jsonStr);
        return parsed;
    }

    public void testModel(String apiKey, String baseUrl, String model) {
        try {
            callAi(apiKey, baseUrl, model, "Say OK", "Test connection", 0.1);
        } catch (Exception e) {
            throw new BusinessException("模型连接测试失败: " + e.getMessage(),
                    org.springframework.http.HttpStatus.BAD_GATEWAY);
        }
    }

    private String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim().replaceAll("/+$", "");
        // 如果 URL 已包含版本路径（/v1, /v2, /v3, /v4 等），不再追加
        if (url.matches(".*/v\\d+$")) {
            return url;
        }
        return url + "/v1";
    }

    private String callAi(String apiKey, String baseUrl, String model, String systemPrompt,
                           String userMessage, double temperature) {
        String url = normalizeBaseUrl(baseUrl) + "/chat/completions";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("temperature", temperature);
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userMessage)
        ));

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.POST, request, Map.class);
            Map<String, Object> responseBody = response.getBody();
            if (responseBody == null || !responseBody.containsKey("choices")) {
                throw new BusinessException("AI 返回格式异常",
                        org.springframework.http.HttpStatus.BAD_GATEWAY);
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> choices = (List<Map<String, Object>>) responseBody.get("choices");
            if (choices.isEmpty()) throw new BusinessException("AI 返回空结果",
                    org.springframework.http.HttpStatus.BAD_GATEWAY);
            @SuppressWarnings("unchecked")
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            return (String) message.get("content");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("AI 服务调用失败: " + e.getMessage(),
                    org.springframework.http.HttpStatus.BAD_GATEWAY);
        }
    }

    private String extractJson(String text) {
        text = text.trim();
        // Try to find JSON block
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        // Try array
        start = text.indexOf('[');
        end = text.lastIndexOf(']');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return text;
    }

    private String toJson(Object obj) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(obj);
        } catch (Exception e) {
            return obj.toString();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJson(String json) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(json, Map.class);
        } catch (Exception e) {
            throw new BusinessException("AI 返回的 JSON 解析失败",
                    org.springframework.http.HttpStatus.BAD_GATEWAY);
        }
    }
}
