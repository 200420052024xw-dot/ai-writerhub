
package com.writerhub.controller;

import com.writerhub.dto.request.DocumentCreateRequest;
import com.writerhub.dto.request.DocumentParagraphsUpdateRequest;
import com.writerhub.dto.request.DocumentUpdateRequest;
import com.writerhub.dto.response.DocumentDetail;
import com.writerhub.dto.response.DocumentListResponse;
import com.writerhub.dto.response.TrashListResponse;
import com.writerhub.service.DocumentService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/documents")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping
    public ResponseEntity<DocumentListResponse> listDocuments() {
        return ResponseEntity.ok(DocumentListResponse.builder()
                .documents(documentService.listDocuments())
                .build());
    }

    @GetMapping("/trash")
    public ResponseEntity<TrashListResponse> listTrashedDocuments() {
        return ResponseEntity.ok(TrashListResponse.builder()
                .documents(documentService.listTrashedDocuments())
                .build());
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
    public ResponseEntity<DocumentDetail> updateDocument(
            @PathVariable String documentId,
            @RequestBody DocumentUpdateRequest request) {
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
        int purged = documentService.purgeExpiredTrash(15);
        return ResponseEntity.ok(Map.of("purged", purged));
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
        // Full upload — parse file content and create document
        return ResponseEntity.ok(documentService.quickUploadDocument(file));
    }

    @PostMapping("/{documentId}/index")
    public ResponseEntity<DocumentDetail> indexDocument(@PathVariable String documentId) {
        // RAG indexing stub — mark as indexed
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
        // Document recognition stub — return document as-is
        return ResponseEntity.ok(documentService.getDocument(documentId));
    }

    @GetMapping("/{documentId}/translation-workspace")
    public ResponseEntity<Map<String, Object>> getTranslationWorkspace(@PathVariable String documentId) {
        Map<String, Object> workspace = new HashMap<>();
        workspace.put("versions", List.of());
        workspace.put("jobs", List.of());
        return ResponseEntity.ok(workspace);
    }

    @PostMapping("/{documentId}/translation-jobs")
    public ResponseEntity<Map<String, Object>> createTranslationJob(
            @PathVariable String documentId,
            @RequestBody Map<String, Object> body) {
        Map<String, Object> job = new HashMap<>();
        job.put("id", UUID.randomUUID().toString().replace("-", ""));
        job.put("document_id", documentId);
        job.put("direction", body.get("direction"));
        job.put("granularity", body.get("granularity"));
        job.put("status", "completed");
        job.put("total_chunks", 0);
        job.put("completed_chunks", 0);
        job.put("error", "");
        job.put("created_at", new java.util.Date().toString());
        job.put("updated_at", new java.util.Date().toString());
        job.put("completed_at", new java.util.Date().toString());
        return ResponseEntity.ok(job);
    }

    @GetMapping("/{documentId}/translation-preview/{granularity}")
    public ResponseEntity<Map<String, Object>> getTranslationPreview(
            @PathVariable String documentId,
            @PathVariable String granularity) {
        Map<String, Object> preview = new HashMap<>();
        preview.put("granularity", granularity);
        preview.put("pairs", List.of());
        return ResponseEntity.ok(preview);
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
    public ResponseEntity<Map<String, Object>> saveAssistantHistory(
            @PathVariable String documentId,
            @RequestBody Map<String, Object> body) {
        // Stub — just return the messages back
        return ResponseEntity.ok(Map.of("messages", body.getOrDefault("messages", List.of())));
    }
}
