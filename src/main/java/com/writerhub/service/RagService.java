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
import java.util.stream.Collectors;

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
            // 1. Retrieve relevant paragraphs from selected documents
            List<Map<String, Object>> retrievalResults = retrieveRelevantParagraphs(documentIds, question);

            // 2. Send retrieval event with actual results
            Map<String, Object> retrievalEvent = Map.of("type", "retrieval", "results", retrievalResults);
            emitter.send(SseEmitter.event().name("message").data(retrievalEvent));

            // 3. Build system prompt with retrieved context
            StringBuilder contextBuilder = new StringBuilder();
            contextBuilder.append("你是一个智能写作助手。请根据以下检索到的文档内容来回答用户的问题。\n");
            contextBuilder.append("如果检索到的内容与问题相关，请基于这些内容回答，并在回答中引用对应的依据编号如 [1]、[2] 等。\n");
            contextBuilder.append("如果检索到的内容与问题无关，请说明情况并基于你的通用知识回答。\n\n");
            contextBuilder.append("以下是检索到的文档内容：\n");
            for (int i = 0; i < retrievalResults.size(); i++) {
                Map<String, Object> result = retrievalResults.get(i);
                String title = (String) result.get("document_title");
                String content = (String) result.get("content");
                contextBuilder.append("[").append(i + 1).append("] 来源：").append(title).append("\n");
                contextBuilder.append(content).append("\n\n");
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
     * Simple keyword-based retrieval: fetch all paragraphs from selected documents,
     * score them by keyword overlap with the question, and return top matches.
     */
    private List<Map<String, Object>> retrieveRelevantParagraphs(List<String> documentIds, String question) {
        if (documentIds == null || documentIds.isEmpty()) {
            return List.of();
        }

        // Collect all paragraphs from selected documents
        List<Map<String, Object>> allParagraphs = new ArrayList<>();
        for (String docId : documentIds) {
            Optional<Document> docOpt = documentRepository.findById(docId);
            if (docOpt.isEmpty()) continue;
            Document doc = docOpt.get();

            List<DocumentParagraph> paragraphs = paragraphRepository.findByDocumentIdOrderByParagraphIndexAsc(docId);
            for (DocumentParagraph p : paragraphs) {
                if (p.getContent() == null || p.getContent().isBlank()) continue;
                allParagraphs.add(Map.of(
                        "chunk_id", p.getId(),
                        "document_id", docId,
                        "document_title", doc.getTitle(),
                        "content", p.getContent(),
                        "paragraph_index", p.getParagraphIndex()
                ));
            }
        }

        if (allParagraphs.isEmpty()) {
            // Fallback: use document content directly
            List<Map<String, Object>> fallback = new ArrayList<>();
            for (String docId : documentIds) {
                Optional<Document> docOpt = documentRepository.findById(docId);
                if (docOpt.isEmpty()) continue;
                Document doc = docOpt.get();
                String content = doc.getContent();
                if (content == null || content.isBlank()) continue;
                // Split into chunks of ~500 chars
                List<String> chunks = splitIntoChunks(content, 500);
                for (int i = 0; i < chunks.size(); i++) {
                    fallback.add(Map.of(
                            "chunk_id", docId + "_chunk_" + i,
                            "document_id", docId,
                            "document_title", doc.getTitle(),
                            "content", chunks.get(i),
                            "paragraph_index", i
                    ));
                }
            }
            allParagraphs = fallback;
        }

        // Simple keyword scoring
        Set<String> keywords = extractKeywords(question);
        List<Map<String, Object>> scored = allParagraphs.stream()
                .map(p -> {
                    String content = (String) p.get("content");
                    long score = keywords.stream().filter(kw -> content.contains(kw)).count();
                    Map<String, Object> result = new HashMap<>(p);
                    result.put("score", keywords.isEmpty() ? 1.0 : (double) score / keywords.size());
                    return result;
                })
                .filter(p -> ((double) p.get("score")) > 0 || keywords.isEmpty())
                .sorted((a, b) -> Double.compare((double) b.get("score"), (double) a.get("score")))
                .limit(5)
                .collect(Collectors.toList());

        // Normalize scores
        double maxScore = scored.stream().mapToDouble(p -> (double) p.get("score")).max().orElse(1.0);
        if (maxScore > 0) {
            for (Map<String, Object> result : scored) {
                double normalized = Math.min(1.0, (double) result.get("score") / maxScore * 0.95 + 0.05);
                result.put("score", Math.round(normalized * 100.0) / 100.0);
            }
        } else {
            for (Map<String, Object> result : scored) {
                result.put("score", 0.5);
            }
        }

        return scored;
    }

    private Set<String> extractKeywords(String text) {
        Set<String> keywords = new LinkedHashSet<>();

        // 1. Extract words split by delimiters (for English and mixed tokens)
        for (String token : text.split("[\\s,，.。!！?？;；:：、\\-]+")) {
            String trimmed = token.trim();
            if (trimmed.length() >= 2) keywords.add(trimmed);
        }

        // 2. Extract Chinese n-grams (2-4 chars) for better matching
        List<String> chineseSegments = new ArrayList<>();
        StringBuilder chineseBuf = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) {
                chineseBuf.append(c);
            } else {
                if (chineseBuf.length() > 0) {
                    chineseSegments.add(chineseBuf.toString());
                    chineseBuf.setLength(0);
                }
                // Also capture alphanumeric tokens (years like 2026, 26年, etc.)
                if (Character.isLetterOrDigit(c)) {
                    StringBuilder alnumBuf = new StringBuilder();
                    while (i < text.length() && Character.isLetterOrDigit(text.charAt(i))) {
                        alnumBuf.append(text.charAt(i));
                        i++;
                    }
                    i--;
                    String alnumToken = alnumBuf.toString();
                    if (alnumToken.length() >= 2) keywords.add(alnumToken);
                }
            }
        }
        if (chineseBuf.length() > 0) {
            chineseSegments.add(chineseBuf.toString());
        }

        // Generate bigrams and trigrams from Chinese segments
        for (String segment : chineseSegments) {
            keywords.add(segment); // full segment
            for (int len = 2; len <= Math.min(4, segment.length()); len++) {
                for (int j = 0; j <= segment.length() - len; j++) {
                    keywords.add(segment.substring(j, j + len));
                }
            }
        }

        // Remove single-character tokens that are too short to be useful
        keywords.removeIf(w -> w.length() < 2);

        return keywords;
    }

    private List<String> splitIntoChunks(String content, int chunkSize) {
        List<String> chunks = new ArrayList<>();
        // Try splitting by paragraphs first
        String[] paragraphs = content.split("\n{2,}");
        StringBuilder current = new StringBuilder();
        for (String para : paragraphs) {
            if (current.length() + para.length() > chunkSize && current.length() > 0) {
                chunks.add(current.toString().trim());
                current.setLength(0);
            }
            if (current.length() > 0) current.append("\n");
            current.append(para);
        }
        if (current.length() > 0) {
            chunks.add(current.toString().trim());
        }
        // If paragraphs are too long, force-split by size
        List<String> result = new ArrayList<>();
        for (String chunk : chunks) {
            if (chunk.length() <= chunkSize * 2) {
                result.add(chunk);
            } else {
                for (int i = 0; i < chunk.length(); i += chunkSize) {
                    result.add(chunk.substring(i, Math.min(i + chunkSize, chunk.length())));
                }
            }
        }
        return result.isEmpty() ? List.of(content.substring(0, Math.min(content.length(), chunkSize))) : result;
    }

    private String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim().replaceAll("/+$", "");
        if (url.matches(".*/v\\d+$")) {
            return url;
        }
        return url + "/v1";
    }
}
