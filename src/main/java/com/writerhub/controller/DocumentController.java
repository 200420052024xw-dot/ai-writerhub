package com.writerhub.controller;

import com.writerhub.dto.request.DocumentCreateRequest;
import com.writerhub.dto.request.DocumentParagraphsUpdateRequest;
import com.writerhub.dto.request.DocumentUpdateRequest;
import com.writerhub.dto.request.TranslationRequest;
import com.writerhub.dto.response.DocumentDetail;
import com.writerhub.dto.response.DocumentListResponse;
import com.writerhub.dto.response.TranslationResponse;
import com.writerhub.dto.response.TrashListResponse;
import com.writerhub.service.DocumentService;
import com.writerhub.service.TranslationService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/documents")
public class DocumentController {

    private final DocumentService documentService;
    private final TranslationService translationService;
    private final Map<String, List<Map<String, Object>>> translationVersions = new ConcurrentHashMap<>();
    private final Map<String, List<Map<String, Object>>> translationJobs = new ConcurrentHashMap<>();

    public DocumentController(DocumentService documentService, TranslationService translationService) {
        this.documentService = documentService;
        this.translationService = translationService;
    }

    @GetMapping
    public ResponseEntity<DocumentListResponse> listDocuments() {
        return ResponseEntity.ok(DocumentListResponse.builder().documents(documentService.listDocuments()).build());
    }

    @GetMapping("/trash")
    public ResponseEntity<TrashListResponse> listTrashedDocuments() {
        return ResponseEntity.ok(TrashListResponse.builder().documents(documentService.listTrashedDocuments()).build());
    }

    @GetMapping("/{documentId}")
    public ResponseEntity<DocumentDetail> getDocument(@PathVariable String documentId) {
        return ResponseEntity.ok(documentService.getDocument(documentId));
    }

    @PostMapping("/new")
    public ResponseEntity<DocumentDetail> createDocument(@RequestBody DocumentCreateRequest request) {
        return ResponseEntity.ok(documentService.createDocument(request));
    }

    @PatchMapping("/{documentId}")
    public ResponseEntity<DocumentDetail> updateDocument(@PathVariable String documentId, @RequestBody DocumentUpdateRequest request) {
        return ResponseEntity.ok(documentService.updateDocument(documentId, request));
    }

    @PutMapping("/{documentId}/paragraphs")
    public ResponseEntity<DocumentDetail> updateDocumentParagraphs(
            @PathVariable String documentId,
            @RequestBody DocumentParagraphsUpdateRequest request) {
        return ResponseEntity.ok(documentService.updateDocumentParagraphs(documentId, request.getParagraphs()));
    }

    @DeleteMapping("/{documentId}")
    public ResponseEntity<Map<String, Boolean>> deleteDocument(@PathVariable String documentId) {
        documentService.trashDocument(documentId);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @PostMapping("/{documentId}/restore")
    public ResponseEntity<Map<String, Boolean>> restoreDocument(@PathVariable String documentId) {
        documentService.restoreDocument(documentId);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @DeleteMapping("/{documentId}/permanent")
    public ResponseEntity<Map<String, Boolean>> permanentDeleteDocument(@PathVariable String documentId) {
        documentService.permanentDeleteDocument(documentId);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @PostMapping("/trash/purge")
    public ResponseEntity<Map<String, Integer>> purgeTrash() {
        return ResponseEntity.ok(Map.of("purged", documentService.purgeExpiredTrash(15)));
    }

    @PostMapping("/upload/quick")
    public ResponseEntity<DocumentDetail> quickUploadDocument(@RequestParam("file") MultipartFile file) throws IOException {
        return ResponseEntity.ok(documentService.quickUploadDocument(file));
    }

    @PostMapping("/upload")
    public ResponseEntity<DocumentDetail> uploadDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "api_key", required = false) String apiKey,
            @RequestParam(value = "base_url", required = false) String baseUrl,
            @RequestParam(value = "model", required = false) String model,
            @RequestParam(value = "vision_model", required = false) String visionModel) throws IOException {
        DocumentDetail document = documentService.quickUploadDocument(file);
        return ResponseEntity.ok(documentService.recognizeDocument(document.getId(), apiKey, baseUrl, model, visionModel));
    }

    @PostMapping("/{documentId}/index")
    public ResponseEntity<DocumentDetail> indexDocument(@PathVariable String documentId) {
        DocumentDetail detail = documentService.getDocument(documentId);
        documentService.updateRagStatus(documentId, "indexed");
        detail.setRagStatus("indexed");
        return ResponseEntity.ok(detail);
    }

    @PostMapping("/{documentId}/recognize")
    public ResponseEntity<DocumentDetail> recognizeDocument(
            @PathVariable String documentId,
            @RequestParam(value = "api_key", required = false) String apiKey,
            @RequestParam(value = "base_url", required = false) String baseUrl,
            @RequestParam(value = "model", required = false) String model,
            @RequestParam(value = "vision_model", required = false) String visionModel) {
        return ResponseEntity.ok(documentService.recognizeDocument(documentId, apiKey, baseUrl, model, visionModel));
    }

    @GetMapping("/{documentId}/translation-workspace")
    public ResponseEntity<Map<String, Object>> getTranslationWorkspace(@PathVariable String documentId) {
        return ResponseEntity.ok(Map.of(
                "versions", translationVersions.getOrDefault(documentId, List.of()),
                "jobs", translationJobs.getOrDefault(documentId, List.of())
        ));
    }

    @PostMapping("/{documentId}/translation-jobs")
    public ResponseEntity<Map<String, Object>> createTranslationJob(
            @PathVariable String documentId,
            @RequestBody Map<String, Object> body) {
        String jobId = UUID.randomUUID().toString().replace("-", "");
        String direction = String.valueOf(body.getOrDefault("direction", "zh-en"));
        String granularity = String.valueOf(body.getOrDefault("granularity", "paragraph"));
        String now = new Date().toString();

        Map<String, Object> job = new LinkedHashMap<>();
        job.put("id", jobId);
        job.put("document_id", documentId);
        job.put("direction", direction);
        job.put("granularity", granularity);
        job.put("status", "running");
        job.put("total_chunks", 1);
        job.put("completed_chunks", 0);
        job.put("error", "");
        job.put("created_at", now);
        job.put("updated_at", now);
        job.put("completed_at", null);
        upsertTranslationJob(documentId, job);

        try {
            DocumentDetail document = documentService.getDocument(documentId);
            List<Map<String, Object>> sourcePairs = buildTranslationPreviewPairs(document, granularity);
            @SuppressWarnings("unchecked")
            Map<String, Object> aiConfig = (Map<String, Object>) body.getOrDefault("ai_config", Map.of());

            String apiKey = String.valueOf(aiConfig.getOrDefault("api_key", ""));
            String baseUrl = String.valueOf(aiConfig.getOrDefault("base_url", "https://api.openai.com/v1"));
            String model = String.valueOf(aiConfig.getOrDefault("model", "default"));
            List<Map<String, Object>> translatedPairs = new ArrayList<>();
            List<Map<String, Object>> chunks = new ArrayList<>();

            job.put("total_chunks", Math.max(1, sourcePairs.size()));
            upsertTranslationJob(documentId, job);

            for (int i = 0; i < sourcePairs.size(); i++) {
                Map<String, Object> sourcePair = sourcePairs.get(i);
                String source = String.valueOf(sourcePair.getOrDefault("source", "")).trim();
                TranslationResponse translated = translationService.translate(TranslationRequest.builder()
                        .text(source)
                        .sourceLang("zh-en".equals(direction) ? "zh" : "en")
                        .targetLang("zh-en".equals(direction) ? "en" : "zh")
                        .apiKey(apiKey)
                        .baseUrl(baseUrl)
                        .model(model)
                        .build());

                Map<String, Object> pair = new LinkedHashMap<>(sourcePair);
                pair.put("target", translated.getTranslatedText());
                translatedPairs.add(pair);

                Map<String, Object> chunk = new LinkedHashMap<>();
                chunk.put("index", i);
                chunk.put("source", source);
                chunk.put("target", translated.getTranslatedText());
                chunk.put("paragraph_pairs", "sentence".equals(granularity) ? List.of() : List.of(pair));
                chunk.put("sentence_pairs", "sentence".equals(granularity) ? List.of(pair) : List.of());
                chunks.add(chunk);

                job.put("completed_chunks", i + 1);
                job.put("updated_at", new Date().toString());
                upsertTranslationJob(documentId, job);
            }

            String sourceText = joinPairField(translatedPairs, "source");
            String targetText = joinPairField(translatedPairs, "target");
            Map<String, Object> version = new LinkedHashMap<>();
            version.put("document_id", documentId);
            version.put("direction", direction);
            version.put("granularity", granularity);
            version.put("source_text", sourceText);
            version.put("source_hash", document.getContentHash());
            version.put("current_source_hash", document.getContentHash());
            version.put("is_stale", false);
            version.put("target_text", targetText);
            version.put("context_summary", "");
            version.put("used_context_summary", false);
            version.put("chunks", chunks);
            version.put("paragraph_pairs", "sentence".equals(granularity) ? List.of() : translatedPairs);
            version.put("sentence_pairs", "sentence".equals(granularity) ? translatedPairs : List.of());
            version.put("options", body.getOrDefault("options", Map.of()));
            version.put("updated_at", new Date().toString());
            upsertTranslationVersion(documentId, direction, granularity, version);

            job.put("status", "completed");
            job.put("completed_chunks", sourcePairs.size());
            job.put("updated_at", new Date().toString());
            job.put("completed_at", new Date().toString());
            upsertTranslationJob(documentId, job);
        } catch (Exception e) {
            job.put("status", "failed");
            job.put("error", e.getMessage() != null ? e.getMessage() : "Translation failed");
            job.put("updated_at", new Date().toString());
            job.put("completed_at", new Date().toString());
            upsertTranslationJob(documentId, job);
        }

        return ResponseEntity.ok(job);
    }

    @GetMapping("/{documentId}/translation-preview/{granularity}")
    public ResponseEntity<Map<String, Object>> getTranslationPreview(@PathVariable String documentId, @PathVariable String granularity) {
        DocumentDetail document = documentService.getDocument(documentId);
        return ResponseEntity.ok(Map.of("granularity", granularity, "pairs", buildTranslationPreviewPairs(document, granularity)));
    }

    private void upsertTranslationJob(String documentId, Map<String, Object> job) {
        translationJobs.compute(documentId, (key, jobs) -> {
            List<Map<String, Object>> next = jobs == null ? new ArrayList<>() : new ArrayList<>(jobs);
            next.removeIf(item -> Objects.equals(item.get("id"), job.get("id")));
            next.add(0, new LinkedHashMap<>(job));
            return next;
        });
    }

    private void upsertTranslationVersion(String documentId, String direction, String granularity, Map<String, Object> version) {
        translationVersions.compute(documentId, (key, versions) -> {
            List<Map<String, Object>> next = versions == null ? new ArrayList<>() : new ArrayList<>(versions);
            next.removeIf(item -> direction.equals(item.get("direction")) && granularity.equals(item.get("granularity")));
            next.add(0, version);
            return next;
        });
    }

    private String joinPairField(List<Map<String, Object>> pairs, String field) {
        return pairs.stream()
                .map(pair -> String.valueOf(pair.getOrDefault(field, "")).trim())
                .filter(value -> !value.isBlank())
                .reduce((left, right) -> left + "\n\n" + right)
                .orElse("");
    }

    private List<Map<String, Object>> buildTranslationPreviewPairs(DocumentDetail document, String granularity) {
        List<Map<String, Object>> paragraphSources = new ArrayList<>();
        if (document.getParagraphs() != null && !document.getParagraphs().isEmpty()) {
            for (DocumentDetail.DocumentParagraphDTO paragraph : document.getParagraphs()) {
                if ("title".equals(paragraph.getType())) continue;
                if (paragraph.getContent() == null || paragraph.getContent().isBlank()) continue;
                paragraphSources.add(pair(paragraph.getContent().trim(), "", paragraph.getId(), null));
            }
        }
        if (paragraphSources.isEmpty() && document.getContent() != null && !document.getContent().isBlank()) {
            Arrays.stream(document.getContent().split("\\n\\s*\\n+"))
                    .map(String::trim)
                    .filter(item -> !item.isBlank())
                    .filter(item -> !item.matches("^#{1,6}\\s+.*"))
                    .forEach(item -> paragraphSources.add(pair(item, "", null, null)));
        }
        if (paragraphSources.isEmpty() && document.getTitle() != null && !document.getTitle().isBlank()) {
            paragraphSources.add(pair(document.getTitle().trim(), "", null, null));
        }
        if (!"sentence".equals(granularity)) {
            return paragraphSources;
        }
        List<Map<String, Object>> sentencePairs = new ArrayList<>();
        int sentenceIndex = 0;
        for (Map<String, Object> paragraph : paragraphSources) {
            for (String sentence : splitSentences(String.valueOf(paragraph.get("source")))) {
                sentencePairs.add(pair(sentence, "", paragraph.get("paragraph_id"), sentenceIndex++));
            }
        }
        return sentencePairs;
    }

    private Map<String, Object> pair(String source, String target, Object paragraphId, Object sentenceIndex) {
        Map<String, Object> pair = new LinkedHashMap<>();
        pair.put("source", source);
        pair.put("target", target);
        pair.put("paragraph_id", paragraphId);
        pair.put("sentence_index", sentenceIndex);
        return pair;
    }

    private List<String> splitSentences(String text) {
        if (text == null || text.isBlank()) return List.of();
        List<String> sentences = new ArrayList<>();
        var matcher = java.util.regex.Pattern.compile("[^。！？!?；;\\n]+[。！？!?；;]?").matcher(text.replaceAll("\\s+", " ").trim());
        while (matcher.find()) {
            String sentence = matcher.group().trim();
            if (!sentence.isBlank()) sentences.add(sentence);
        }
        return sentences.isEmpty() ? List.of(text.trim()) : sentences;
    }

    @GetMapping("/{documentId}/export/docx")
    public ResponseEntity<byte[]> exportDocx(@PathVariable String documentId) {
        DocumentDetail doc = documentService.getDocument(documentId);
        String content = doc.getTitle() + "\n\n" + (doc.getContent() != null ? doc.getContent() : "");
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        String safeName = doc.getTitle().replaceAll("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]", "_");
        String encodedName = java.net.URLEncoder.encode(safeName + ".docx", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName)
                .body(bytes);
    }

    @GetMapping("/{documentId}/export/pdf")
    public ResponseEntity<byte[]> exportPdf(@PathVariable String documentId) {
        DocumentDetail doc = documentService.getDocument(documentId);
        String content = doc.getTitle() + "\n\n" + (doc.getContent() != null ? doc.getContent() : "");
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        String safeName = doc.getTitle().replaceAll("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]", "_");
        String encodedName = java.net.URLEncoder.encode(safeName + ".pdf", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName)
                .body(bytes);
    }

    @GetMapping("/{documentId}/assistant-history")
    public ResponseEntity<Map<String, Object>> getAssistantHistory(@PathVariable String documentId) {
        return ResponseEntity.ok(Map.of("messages", List.of()));
    }

    @PutMapping("/{documentId}/assistant-history")
    public ResponseEntity<Map<String, Object>> saveAssistantHistory(@PathVariable String documentId, @RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(Map.of("messages", body.getOrDefault("messages", List.of())));
    }
}
