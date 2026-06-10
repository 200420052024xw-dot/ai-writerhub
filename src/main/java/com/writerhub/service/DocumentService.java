
package com.writerhub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.writerhub.dto.request.DocumentCreateRequest;
import com.writerhub.dto.request.DocumentParagraphsUpdateRequest.DocumentParagraphInput;
import com.writerhub.dto.request.DocumentUpdateRequest;
import com.writerhub.dto.response.DocumentDetail;
import com.writerhub.dto.response.DocumentSummary;
import com.writerhub.entity.Document;
import com.writerhub.entity.DocumentParagraph;
import com.writerhub.exception.BusinessException;
import com.writerhub.exception.ResourceNotFoundException;
import com.writerhub.repository.DocumentParagraphRepository;
import com.writerhub.repository.DocumentRepository;
import com.writerhub.repository.ChatMessageRepository;
import com.writerhub.security.UserContext;
import com.writerhub.util.ContentHashUtil;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final DocumentParagraphRepository paragraphRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ContentHashUtil contentHashUtil;
    private final ObjectMapper objectMapper;

    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of("txt", "md", "doc", "docx", "pdf", "ppt", "pptx");
    private static final Pattern CHINESE_PATTERN = Pattern.compile("[\\u3400-\\u9fff]");
    private static final Pattern LATIN_PATTERN = Pattern.compile("[A-Za-z]");

    public DocumentService(DocumentRepository documentRepository, DocumentParagraphRepository paragraphRepository,
                           ChatMessageRepository chatMessageRepository,
                           ContentHashUtil contentHashUtil, ObjectMapper objectMapper) {
        this.documentRepository = documentRepository;
        this.paragraphRepository = paragraphRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.contentHashUtil = contentHashUtil;
        this.objectMapper = objectMapper;
    }

    private String getCurrentUserId() {
        String userId = UserContext.getUserId();
        if (userId == null) {
            throw new BusinessException("未登录", HttpStatus.UNAUTHORIZED);
        }
        return userId;
    }

    public List<DocumentSummary> listDocuments() {
        String userId = getCurrentUserId();
        return documentRepository.findByUserIdAndDeletedAtIsNullOrderByLastSavedAtDesc(userId)
                .stream()
                .map(this::toDocumentSummary)
                .collect(Collectors.toList());
    }

    public List<DocumentSummary> listTrashedDocuments() {
        String userId = getCurrentUserId();
        return documentRepository.findByUserIdAndDeletedAtIsNotNullOrderByDeletedAtDesc(userId)
                .stream()
                .map(this::toDocumentSummary)
                .collect(Collectors.toList());
    }

    public DocumentDetail getDocument(String documentId) {
        return getDocument(documentId, false);
    }

    public DocumentDetail getDocument(String documentId, boolean includeTrashed) {
        String userId = getCurrentUserId();
        Optional<Document> document = includeTrashed
                ? documentRepository.findByIdAndUserId(documentId, userId)
                : documentRepository.findByIdAndUserIdAndDeletedAtIsNull(documentId, userId);

        if (document.isEmpty()) {
            throw new ResourceNotFoundException("document not found");
        }

        List<DocumentParagraph> paragraphs = paragraphRepository.findByDocumentIdOrderByParagraphIndexAsc(documentId);
        return toDocumentDetail(document.get(), paragraphs);
    }

    @Transactional
    public DocumentDetail createDocument(DocumentCreateRequest request) {
        String userId = getCurrentUserId();
        String documentId = UUID.randomUUID().toString().replace("-", "");
        LocalDateTime timestamp = LocalDateTime.now();

        List<DocumentParagraphInput> paragraphs = markdownToParagraphInputs(request.getContent(), request.getTitle());
        String title = titleFromParagraphs(paragraphs, request.getTitle());
        String content = paragraphsToMarkdown(paragraphs);
        String glossaryJson = serializeGlossary(request.getGlossary());
        String language = request.getLanguage() != null ? request.getLanguage() : detectDocumentLanguage(title + "\n" + content);

        Document document = Document.builder()
                .id(documentId)
                .userId(userId)
                .title(title)
                .content(content)
                .contentHash(contentHashUtil.hash(content))
                .ragStatus("not_indexed")
                .language(language)
                .glossaryJson(glossaryJson)
                .lastSavedAt(timestamp)
                .build();

        documentRepository.save(document);
        replaceDocumentParagraphs(documentId, paragraphs, timestamp);

        return getDocument(documentId);
    }

    @Transactional
    public DocumentDetail updateDocument(String documentId, DocumentUpdateRequest request) {
        Document current = documentRepository.findByIdAndUserIdAndDeletedAtIsNull(documentId, getCurrentUserId())
                .orElseThrow(() -> new ResourceNotFoundException("document not found"));

        String nextTitle = request.getTitle() != null ? request.getTitle() : current.getTitle();
        String nextContent = request.getContent() != null ? request.getContent() : current.getContent();
        List<DocumentCreateRequest.GlossaryEntry> nextGlossary = request.getGlossary() != null ? request.getGlossary() : parseGlossary(current.getGlossaryJson());
        String nextLanguage = request.getLanguage() != null ? request.getLanguage() : current.getLanguage();

        List<DocumentParagraphInput> nextParagraphs = null;
        if (request.getContent() != null) {
            nextParagraphs = markdownToParagraphInputs(nextContent, nextTitle);
            nextTitle = titleFromParagraphs(nextParagraphs, nextTitle);
            nextContent = paragraphsToMarkdown(nextParagraphs);
        }

        String glossaryJson = serializeGlossary(nextGlossary);
        String nextHash = contentHashUtil.hash(nextContent);
        String nextStatus = current.getRagStatus();

        if (!nextHash.equals(current.getContentHash())) {
            if ("not_indexed".equals(current.getRagStatus())) {
                nextStatus = "not_indexed";
            } else if (List.of("indexed", "outdated", "failed").contains(current.getRagStatus())) {
                nextStatus = "outdated";
            }
        }

        LocalDateTime timestamp = LocalDateTime.now();
        Document updated = Document.builder()
                .id(documentId)
                .userId(current.getUserId())
                .title(nextTitle.strip().isEmpty() ? "无标题文档" : nextTitle)
                .content(nextContent)
                .contentHash(nextHash)
                .ragStatus(nextStatus)
                .language(nextLanguage)
                .glossaryJson(glossaryJson)
                .lastSavedAt(timestamp)
                .lastIndexedAt(current.getLastIndexedAt())
                .deletedAt(current.getDeletedAt())
                .build();

        documentRepository.save(updated);

        if (nextParagraphs != null) {
            replaceDocumentParagraphs(documentId, nextParagraphs, timestamp);
        }

        return getDocument(documentId);
    }

    @Transactional
    public DocumentDetail updateDocumentParagraphs(String documentId, List<DocumentParagraphInput> paragraphs) {
        Document current = documentRepository.findByIdAndUserIdAndDeletedAtIsNull(documentId, getCurrentUserId())
                .orElseThrow(() -> new ResourceNotFoundException("document not found"));

        LocalDateTime timestamp = LocalDateTime.now();
        List<DocumentParagraphInput> normalized = paragraphs != null && !paragraphs.isEmpty()
                ? paragraphs
                : List.of(
                        DocumentParagraphInput.builder().type("title").level(0).content(current.getTitle()).build(),
                        DocumentParagraphInput.builder().type("paragraph").level(0).content("").build()
                );

        String nextTitle = titleFromParagraphs(normalized, current.getTitle());
        String nextContent = paragraphsToMarkdown(normalized);
        String nextHash = contentHashUtil.hash(nextContent);
        String nextStatus = current.getRagStatus();

        if (!nextHash.equals(current.getContentHash())) {
            if ("not_indexed".equals(current.getRagStatus())) {
                nextStatus = "not_indexed";
            } else if (List.of("indexed", "outdated", "failed").contains(current.getRagStatus())) {
                nextStatus = "outdated";
            }
        }

        replaceDocumentParagraphs(documentId, normalized, timestamp);

        Document updated = Document.builder()
                .id(documentId)
                .userId(current.getUserId())
                .title(nextTitle)
                .content(nextContent)
                .contentHash(nextHash)
                .ragStatus(nextStatus)
                .language(current.getLanguage())
                .glossaryJson(current.getGlossaryJson())
                .lastSavedAt(timestamp)
                .lastIndexedAt(current.getLastIndexedAt())
                .deletedAt(current.getDeletedAt())
                .build();

        documentRepository.save(updated);

        return getDocument(documentId);
    }

    @Transactional
    public void updateRagStatus(String documentId, String status) {
        Document document = documentRepository.findByIdAndUserIdAndDeletedAtIsNull(documentId, getCurrentUserId())
                .orElseThrow(() -> new ResourceNotFoundException("document not found"));
        document.setRagStatus(status);
        if ("indexed".equals(status)) {
            document.setLastIndexedAt(LocalDateTime.now());
        }
        documentRepository.save(document);
    }

    @Transactional
    public void trashDocument(String documentId) {
        getDocument(documentId);
        Document document = documentRepository.findById(documentId).orElseThrow();
        document.setDeletedAt(LocalDateTime.now());
        document.setRagStatus("not_indexed");
        documentRepository.save(document);
    }

    @Transactional
    public void restoreDocument(String documentId) {
        Document document = documentRepository.findByIdAndUserId(documentId, getCurrentUserId())
                .orElseThrow(() -> new ResourceNotFoundException("document not found"));

        if (document.getDeletedAt() == null) {
            throw new BusinessException("文档不在回收站中", HttpStatus.BAD_REQUEST);
        }

        document.setDeletedAt(null);
        documentRepository.save(document);
    }

    @Transactional
    public void permanentDeleteDocument(String documentId) {
        Document document = documentRepository.findByIdAndUserId(documentId, getCurrentUserId())
                .orElseThrow(() -> new ResourceNotFoundException("document not found"));

        if (document.getDeletedAt() == null) {
            throw new BusinessException("文档不在回收站中，请使用普通删除", HttpStatus.BAD_REQUEST);
        }

        deleteDocument(documentId);
    }

    @Transactional
    public void deleteDocument(String documentId) {
        chatMessageRepository.deleteByDocumentId(documentId);
        paragraphRepository.deleteByDocumentId(documentId);
        documentRepository.deleteById(documentId);
    }

    @Transactional
    public int purgeExpiredTrash(int maxAgeDays) {
        String userId = getCurrentUserId();
        LocalDateTime cutoff = LocalDateTime.now().minusDays(maxAgeDays);
        List<Document> expiredDocs = documentRepository.findByUserIdAndDeletedAtIsNotNullOrderByDeletedAtDesc(userId)
                .stream()
                .filter(doc -> doc.getDeletedAt() != null && doc.getDeletedAt().isBefore(cutoff))
                .collect(Collectors.toList());

        for (Document doc : expiredDocs) {
            deleteDocument(doc.getId());
        }

        return expiredDocs.size();
    }

    @Transactional
    public DocumentDetail quickUploadDocument(MultipartFile file) throws IOException {
        String userId = getCurrentUserId();
        String documentId = UUID.randomUUID().toString().replace("-", "");
        LocalDateTime timestamp = LocalDateTime.now();

        String originalFilename = file.getOriginalFilename();
        String suffix = originalFilename != null ? getFileExtension(originalFilename).toLowerCase() : "txt";

        if (!SUPPORTED_EXTENSIONS.contains(suffix)) {
            throw new BusinessException("不支持的文件格式：" + suffix, HttpStatus.BAD_REQUEST);
        }

        Path storagePath = Paths.get("storage", "documents", "originals");
        Files.createDirectories(storagePath);
        Path filePath = storagePath.resolve(documentId + "." + suffix);
        file.transferTo(filePath.toFile());

        String title = originalFilename != null ? getFilenameWithoutExtension(originalFilename) : "无标题文档";

        Document document = Document.builder()
                .id(documentId)
                .userId(userId)
                .title(title)
                .content("")
                .contentHash(contentHashUtil.hash(""))
                .ragStatus("recognizing")
                .language("zh")
                .glossaryJson("[]")
                .lastSavedAt(timestamp)
                .build();

        documentRepository.save(document);

        return getDocument(documentId);
    }

    private void replaceDocumentParagraphs(String documentId, List<DocumentParagraphInput> paragraphs, LocalDateTime timestamp) {
        Map<String, LocalDateTime> existingCreatedAt = paragraphRepository.findByDocumentIdOrderByParagraphIndexAsc(documentId)
                .stream()
                .collect(Collectors.toMap(DocumentParagraph::getId, DocumentParagraph::getCreatedAt));

        Set<String> seenIds = new HashSet<>();
        List<DocumentParagraph> toSave = new ArrayList<>();

        for (int i = 0; i < paragraphs.size(); i++) {
            DocumentParagraphInput input = paragraphs.get(i);
            String paragraphId = input.getId() != null && existingCreatedAt.containsKey(input.getId())
                    ? input.getId()
                    : UUID.randomUUID().toString().replace("-", "");

            seenIds.add(paragraphId);

            String type = normalizeParagraphType(input.getType());
            int level = normalizeParagraphLevel(input.getLevel(), type);
            String content = input.getContent() != null ? input.getContent() : "";
            LocalDateTime createdAt = existingCreatedAt.getOrDefault(paragraphId, timestamp);

            DocumentParagraph paragraph = DocumentParagraph.builder()
                    .id(paragraphId)
                    .documentId(documentId)
                    .paragraphIndex(i)
                    .type(type)
                    .level(level)
                    .content(content)
                    .contentHash(contentHashUtil.hash(content))
                    .createdAt(createdAt)
                    .updatedAt(timestamp)
                    .build();

            toSave.add(paragraph);
        }

        paragraphRepository.saveAll(toSave);

        if (!seenIds.isEmpty()) {
            paragraphRepository.findByDocumentIdOrderByParagraphIndexAsc(documentId)
                    .stream()
                    .filter(p -> !seenIds.contains(p.getId()))
                    .forEach(p -> paragraphRepository.delete(p));
        } else {
            paragraphRepository.deleteByDocumentId(documentId);
        }
    }

    private DocumentSummary toDocumentSummary(Document document) {
        return DocumentSummary.builder()
                .id(document.getId())
                .title(document.getTitle())
                .contentHash(document.getContentHash())
                .ragStatus(document.getRagStatus())
                .language(document.getLanguage())
                .lastSavedAt(document.getLastSavedAt())
                .lastIndexedAt(document.getLastIndexedAt())
                .deletedAt(document.getDeletedAt())
                .build();
    }

    private DocumentDetail toDocumentDetail(Document document, List<DocumentParagraph> paragraphs) {
        List<DocumentDetail.DocumentParagraphDTO> paragraphDTOs = paragraphs.stream()
                .map(p -> DocumentDetail.DocumentParagraphDTO.builder()
                        .id(p.getId())
                        .documentId(p.getDocumentId())
                        .paragraphIndex(p.getParagraphIndex())
                        .type(p.getType())
                        .level(p.getLevel())
                        .content(p.getContent())
                        .contentHash(p.getContentHash())
                        .build())
                .collect(Collectors.toList());

        List<DocumentDetail.GlossaryEntry> glossary = parseGlossary(document.getGlossaryJson()).stream()
                .map(g -> DocumentDetail.GlossaryEntry.builder()
                        .term(g.getTerm())
                        .definition(g.getDefinition())
                        .build())
                .collect(Collectors.toList());

        return DocumentDetail.builder()
                .id(document.getId())
                .title(document.getTitle())
                .contentHash(document.getContentHash())
                .ragStatus(document.getRagStatus())
                .language(document.getLanguage())
                .lastSavedAt(document.getLastSavedAt())
                .lastIndexedAt(document.getLastIndexedAt())
                .deletedAt(document.getDeletedAt())
                .content(document.getContent())
                .paragraphs(paragraphDTOs)
                .glossary(glossary)
                .build();
    }

    private String normalizeParagraphType(String type) {
        if (type == null) return "paragraph";
        return switch (type.toLowerCase()) {
            case "title", "heading", "paragraph", "list", "table" -> type.toLowerCase();
            default -> "paragraph";
        };
    }

    private int normalizeParagraphLevel(Integer level, String paragraphType) {
        if (level == null) level = 0;
        return switch (paragraphType) {
            case "title" -> 0;
            case "heading" -> Math.max(1, Math.min(4, level));
            default -> Math.max(0, Math.min(4, level));
        };
    }

    private String detectDocumentLanguage(String text) {
        if (text == null || text.isEmpty()) return "zh";
        long chineseCount = CHINESE_PATTERN.matcher(text).results().count();
        long latinCount = LATIN_PATTERN.matcher(text).results().count();
        return chineseCount >= Math.max(1, latinCount * 0.2) ? "zh" : "en";
    }

    private List<DocumentParagraphInput> markdownToParagraphInputs(String markdown, String title) {
        if (markdown == null) markdown = "";
        String text = markdown.replace("\r\n", "\n").replaceAll("(?m)^<!-- 第.*$", "").strip();
        String[] blocks = text.split("\n\n");

        List<DocumentParagraphInput> paragraphs = new ArrayList<>();
        int currentLevel = 0;

        for (String block : blocks) {
            String stripped = block.strip();
            if (stripped.isEmpty()) continue;

            String[] parts = stripped.split(" ", 2);
            if (parts.length == 2 && parts[0].startsWith("#") && parts[0].length() <= 6) {
                int level = parts[0].length();
                if (level == 1) {
                    paragraphs.add(DocumentParagraphInput.builder()
                            .type("title")
                            .level(0)
                            .content(parts[1].strip())
                            .build());
                    currentLevel = 0;
                } else {
                    paragraphs.add(DocumentParagraphInput.builder()
                            .type("heading")
                            .level(Math.max(1, Math.min(4, level - 1)))
                            .content(parts[1].strip())
                            .build());
                    currentLevel = level - 1;
                }
            } else if (stripped.contains("\n") && stripped.lines().allMatch(line -> line.strip().startsWith("|"))) {
                paragraphs.add(DocumentParagraphInput.builder()
                        .type("table")
                        .level(currentLevel)
                        .content(stripped)
                        .build());
            } else if (stripped.lines().allMatch(line -> {
                String l = line.strip();
                return l.startsWith("-") || l.startsWith("*") || l.startsWith("+") ||
                       (l.matches("^\\d+\\.\\s+.*"));
            })) {
                paragraphs.add(DocumentParagraphInput.builder()
                        .type("list")
                        .level(currentLevel)
                        .content(stripped)
                        .build());
            } else {
                paragraphs.add(DocumentParagraphInput.builder()
                        .type("paragraph")
                        .level(currentLevel)
                        .content(stripped)
                        .build());
            }
        }

        if (title != null && !title.strip().isEmpty() && paragraphs.stream().noneMatch(p -> "title".equals(p.getType()))) {
            paragraphs.add(0, DocumentParagraphInput.builder()
                    .type("title")
                    .level(0)
                    .content(title.strip())
                    .build());
        }

        if (paragraphs.isEmpty()) {
            paragraphs.add(DocumentParagraphInput.builder()
                    .type("title")
                    .level(0)
                    .content(title != null && !title.strip().isEmpty() ? title.strip() : "无标题文档")
                    .build());
            paragraphs.add(DocumentParagraphInput.builder()
                    .type("paragraph")
                    .level(0)
                    .content("")
                    .build());
        } else if (paragraphs.size() == 1 && "title".equals(paragraphs.get(0).getType())) {
            paragraphs.add(DocumentParagraphInput.builder()
                    .type("paragraph")
                    .level(0)
                    .content("")
                    .build());
        }

        return paragraphs;
    }

    private String paragraphsToMarkdown(List<DocumentParagraphInput> paragraphs) {
        List<String> parts = new ArrayList<>();
        for (DocumentParagraphInput p : paragraphs) {
            String content = p.getContent() != null ? p.getContent() : "";
            if ("title".equals(p.getType())) {
                parts.add("# " + content);
            } else if ("heading".equals(p.getType())) {
                int level = p.getLevel() != null ? p.getLevel() : 1;
                parts.add("#".repeat(Math.min(6, level + 1)) + " " + content);
            } else {
                parts.add(content);
            }
        }
        return String.join("\n\n", parts);
    }

    private String titleFromParagraphs(List<DocumentParagraphInput> paragraphs, String fallback) {
        return paragraphs.stream()
                .filter(p -> "title".equals(p.getType()) && p.getContent() != null && !p.getContent().strip().isEmpty())
                .findFirst()
                .map(p -> p.getContent().strip())
                .orElse(fallback != null ? fallback.strip() : "无标题文档");
    }

    private String serializeGlossary(List<DocumentCreateRequest.GlossaryEntry> glossary) {
        if (glossary == null || glossary.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(glossary);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private List<DocumentCreateRequest.GlossaryEntry> parseGlossary(String json) {
        if (json == null || json.isEmpty()) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<DocumentCreateRequest.GlossaryEntry>>() {});
        } catch (JsonProcessingException e) {
            return new ArrayList<>();
        }
    }

    private String getFileExtension(String filename) {
        int lastDot = filename.lastIndexOf('.');
        return lastDot > 0 ? filename.substring(lastDot + 1) : "";
    }

    private String getFilenameWithoutExtension(String filename) {
        int lastDot = filename.lastIndexOf('.');
        return lastDot > 0 ? filename.substring(0, lastDot) : filename;
    }
}
