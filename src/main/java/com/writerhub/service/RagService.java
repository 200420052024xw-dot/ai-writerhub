package com.writerhub.service;

import com.writerhub.entity.Document;
import com.writerhub.entity.DocumentParagraph;
import com.writerhub.exception.BusinessException;
import com.writerhub.repository.DocumentParagraphRepository;
import com.writerhub.repository.DocumentRepository;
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
    private final DocumentRepository documentRepository;
    private final DocumentParagraphRepository paragraphRepository;

    public RagService(RestTemplate restTemplate, DocumentRepository documentRepository,
                      DocumentParagraphRepository paragraphRepository) {
        this.restTemplate = restTemplate;
        this.documentRepository = documentRepository;
        this.paragraphRepository = paragraphRepository;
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
            // 1. Always fetch ALL selected documents' content as context
            List<Map<String, Object>> retrievalResults = buildDocumentContext(documentIds);

            // 2. Send retrieval event with results
            Map<String, Object> retrievalEvent = Map.of("type", "retrieval", "results", retrievalResults);
            emitter.send(SseEmitter.event().name("message").data(retrievalEvent));

            // 3. Build system prompt with document context
            StringBuilder contextBuilder = new StringBuilder();
            if (retrievalResults.isEmpty()) {
                contextBuilder.append("你是一个智能写作助手。当前没有选择任何文档，请基于你的通用知识回答用户的问题。\n");
            } else {
                contextBuilder.append("你是一个智能写作助手。以下是用户选择的知识库文档内容，请严格基于这些文档内容来回答用户的问题。\n");
                contextBuilder.append("请在回答中引用对应的依据编号如 [1]、[2] 等。\n");
                contextBuilder.append("如果文档中确实没有与问题相关的信息，再基于通用知识回答，并说明未在文档中找到相关信息。\n\n");
                contextBuilder.append("知识库文档内容如下：\n");
                for (int i = 0; i < retrievalResults.size(); i++) {
                    Map<String, Object> result = retrievalResults.get(i);
                    String title = (String) result.get("document_title");
                    String content = (String) result.get("content");
                    contextBuilder.append("[").append(i + 1).append("] 文档：").append(title).append("\n");
                    contextBuilder.append(content).append("\n\n");
                }
            }
            String systemPrompt = contextBuilder.toString();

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

    /**
     * Build document context from selected documents.
     * When documents are selected, always include their content as context for the AI.
     * Uses paragraphs if available, otherwise falls back to document content.
     */
    private List<Map<String, Object>> buildDocumentContext(List<String> documentIds) {
        if (documentIds == null || documentIds.isEmpty()) {
            return List.of();
        }

        List<Map<String, Object>> results = new ArrayList<>();
        for (String docId : documentIds) {
            Optional<Document> docOpt = documentRepository.findById(docId);
            if (docOpt.isEmpty()) continue;
            Document doc = docOpt.get();

            // Try paragraphs first
            List<DocumentParagraph> paragraphs = paragraphRepository.findByDocumentIdOrderByParagraphIndexAsc(docId);
            if (!paragraphs.isEmpty()) {
                for (DocumentParagraph p : paragraphs) {
                    if (p.getContent() == null || p.getContent().isBlank()) continue;
                    results.add(Map.of(
                            "chunk_id", p.getId(),
                            "document_id", docId,
                            "document_title", doc.getTitle(),
                            "content", p.getContent(),
                            "score", 1.0
                    ));
                }
            } else {
                // No paragraphs — use document content directly
                String content = doc.getContent();
                if (content == null || content.isBlank()) continue;
                results.add(Map.of(
                        "chunk_id", docId + "_content",
                        "document_id", docId,
                        "document_title", doc.getTitle(),
                        "content", content,
                        "score", 1.0
                ));
            }
        }
        return results;
    }

    private String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim().replaceAll("/+$", "");
        if (url.matches(".*/v\\d+$")) {
            return url;
        }
        return url + "/v1";
    }
}
