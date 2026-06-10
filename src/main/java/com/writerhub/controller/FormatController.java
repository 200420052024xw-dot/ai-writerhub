package com.writerhub.controller;

import com.writerhub.service.FormatService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/format")
public class FormatController {

    private final FormatService formatService;

    public FormatController(FormatService formatService) {
        this.formatService = formatService;
    }

    @PostMapping("/parse")
    public ResponseEntity<Map<String, Object>> parse(@RequestBody Map<String, Object> body) {
        String apiKey = (String) body.get("api_key");
        String baseUrl = (String) body.get("base_url");
        String model = (String) body.get("model");
        String prompt = (String) body.get("prompt");
        @SuppressWarnings("unchecked")
        Map<String, Object> currentConfig = (Map<String, Object>) body.get("current_config");

        Map<String, Object> config = formatService.parseFormatPrompt(apiKey, baseUrl, model, prompt, currentConfig);
        return ResponseEntity.ok(Map.of("config", config));
    }

    @PostMapping("/organize")
    public ResponseEntity<Map<String, Object>> organize(@RequestBody Map<String, Object> body) {
        String apiKey = (String) body.get("api_key");
        String baseUrl = (String) body.get("base_url");
        String model = (String) body.get("model");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> paragraphs = (List<Map<String, Object>>) body.get("paragraphs");
        @SuppressWarnings("unchecked")
        Map<String, Object> config = (Map<String, Object>) body.get("config");

        Map<String, Object> result = formatService.organizeParagraphs(apiKey, baseUrl, model, paragraphs, config);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/export/docx")
    public ResponseEntity<byte[]> exportDocx(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        String title = (String) body.getOrDefault("title", "document");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> paragraphs = (List<Map<String, Object>>) body.get("paragraphs");

        // Build a minimal DOCX (simplified — returns plain text as docx placeholder)
        StringBuilder sb = new StringBuilder();
        if (paragraphs != null) {
            for (Map<String, Object> p : paragraphs) {
                String content = (String) p.getOrDefault("content", "");
                sb.append(content).append("\n");
            }
        }

        byte[] docxBytes = generateSimpleDocx(title, sb.toString());

        String safeName = title.replaceAll("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]", "_");
        String encodedName = java.net.URLEncoder.encode(safeName + ".docx", StandardCharsets.UTF_8);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encodedName)
                .body(docxBytes);
    }

    @PostMapping("/test-model")
    public ResponseEntity<Map<String, Boolean>> testModel(@RequestBody Map<String, String> body) {
        String apiKey = body.get("api_key");
        String baseUrl = body.get("base_url");
        String model = body.get("model");

        formatService.testModel(apiKey, baseUrl, model);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    private byte[] generateSimpleDocx(String title, String content) {
        // Minimal DOCX structure (ZIP-based XML)
        // For a real implementation, use Apache POI. This returns a basic valid DOCX.
        try {
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(baos);

            // [Content_Types].xml
            zos.putNextEntry(new java.util.zip.ZipEntry("[Content_Types].xml"));
            zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
                    "</Types>").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            // _rels/.rels
            zos.putNextEntry(new java.util.zip.ZipEntry("_rels/.rels"));
            zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
                    "</Relationships>").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            // word/document.xml
            zos.putNextEntry(new java.util.zip.ZipEntry("word/document.xml"));
            StringBuilder docXml = new StringBuilder();
            docXml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
            docXml.append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">");
            docXml.append("<w:body>");
            docXml.append("<w:p><w:r><w:t>").append(escapeXml(title)).append("</w:t></w:r></w:p>");
            for (String line : content.split("\n")) {
                if (!line.trim().isEmpty()) {
                    docXml.append("<w:p><w:r><w:t>").append(escapeXml(line)).append("</w:t></w:r></w:p>");
                }
            }
            docXml.append("</w:body></w:document>");
            zos.write(docXml.toString().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.finish();
            zos.close();
            return baos.toByteArray();
        } catch (Exception e) {
            return content.getBytes(StandardCharsets.UTF_8);
        }
    }

    private String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
