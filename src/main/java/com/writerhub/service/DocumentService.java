
package com.writerhub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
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
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

@Service
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final DocumentParagraphRepository paragraphRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ContentHashUtil contentHashUtil;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of("txt", "md", "doc", "docx", "pdf", "ppt", "pptx", "png", "jpg", "jpeg", "webp");
    private static final Set<String> OFFICE_EXTENSIONS = Set.of("doc", "docx", "ppt", "pptx");
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp");
    private static final int PDF_RENDER_DPI = 120;
    private static final int TEXT_IMAGE_WIDTH = 1240;
    private static final int TEXT_IMAGE_HEIGHT = 1754;
    private static final Pattern CHINESE_PATTERN = Pattern.compile("[\\u3400-\\u9fff]");
    private static final Pattern LATIN_PATTERN = Pattern.compile("[A-Za-z]");

    public DocumentService(DocumentRepository documentRepository, DocumentParagraphRepository paragraphRepository,
                           ChatMessageRepository chatMessageRepository,
                           ContentHashUtil contentHashUtil, ObjectMapper objectMapper, RestTemplate restTemplate) {
        this.documentRepository = documentRepository;
        this.paragraphRepository = paragraphRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.contentHashUtil = contentHashUtil;
        this.objectMapper = objectMapper;
        this.restTemplate = restTemplate;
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

        Path storagePath = Paths.get("storage", "documents", "originals").toAbsolutePath().normalize();
        Files.createDirectories(storagePath);
        Path filePath = storagePath.resolve(documentId + "." + suffix);
        try (var inputStream = file.getInputStream()) {
            Files.copy(inputStream, filePath, StandardCopyOption.REPLACE_EXISTING);
        }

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

    @Transactional
    public DocumentDetail recognizeDocument(String documentId, String apiKey, String baseUrl, String model, String visionModel) {
        Document current = documentRepository.findByIdAndUserIdAndDeletedAtIsNull(documentId, getCurrentUserId())
                .orElseThrow(() -> new ResourceNotFoundException("document not found"));

        LocalDateTime timestamp = LocalDateTime.now();
        try {
            Path originalFile = findOriginalFile(documentId)
                    .orElseThrow(() -> new BusinessException("原始文件不存在，请重新上传", HttpStatus.NOT_FOUND));
            String content = recognizeOriginalFile(originalFile, documentId, apiKey, baseUrl, model, visionModel);
            List<DocumentParagraphInput> paragraphs = markdownToParagraphInputs(content, current.getTitle());
            String title = titleFromParagraphs(paragraphs, inferTitle(originalFile.getFileName().toString(), content));
            String normalizedContent = paragraphsToMarkdown(paragraphs);

            current.setTitle(title);
            current.setContent(normalizedContent);
            current.setContentHash(contentHashUtil.hash(normalizedContent));
            current.setLanguage(detectDocumentLanguage(title + "\n" + normalizedContent));
            current.setRagStatus("not_indexed");
            current.setLastSavedAt(timestamp);
            current.setLastIndexedAt(null);

            documentRepository.save(current);
            replaceDocumentParagraphs(documentId, paragraphs, timestamp);
            return getDocument(documentId);
        } catch (BusinessException e) {
            current.setRagStatus("failed");
            documentRepository.save(current);
            throw e;
        } catch (Exception e) {
            current.setRagStatus("failed");
            documentRepository.save(current);
            throw new BusinessException("文档解析失败：" + e.getMessage(), HttpStatus.BAD_REQUEST);
        }
    }

    private Optional<Path> findOriginalFile(String documentId) throws IOException {
        Path storagePath = Paths.get("storage", "documents", "originals");
        if (!Files.isDirectory(storagePath)) {
            return Optional.empty();
        }
        try (var paths = Files.list(storagePath)) {
            return paths
                    .filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        return name.equals(documentId) || name.startsWith(documentId + ".");
                    })
                    .findFirst();
        }
    }

    private String extractOriginalFileContent(Path file, String fallbackTitle) throws IOException {
        String extension = getFileExtension(file.getFileName().toString()).toLowerCase();
        return switch (extension) {
            case "txt", "md" -> readTextFile(file);
            case "docx" -> readDocxFile(file);
            default -> fallbackTitle != null && !fallbackTitle.isBlank()
                    ? "# " + fallbackTitle
                    : "无法直接解析该文件格式，请在编辑器中补充文档内容。";
        };
    }

    private String recognizeOriginalFile(Path file, String documentId, String apiKey, String baseUrl, String model, String visionModel) throws IOException {
        String extension = getFileExtension(file.getFileName().toString()).toLowerCase();
        String resolvedModel = requireVisionConfig(apiKey, baseUrl, model, visionModel);
        List<String> imageUrls = fileToImageUrls(file, extension, documentId);
        if (imageUrls.isEmpty()) {
            throw new BusinessException("文档未生成可识别页面", HttpStatus.BAD_REQUEST);
        }

        List<String> pageContents = new ArrayList<>();
        for (int i = 0; i < imageUrls.size(); i++) {
            String content = callVisionModel(imageUrls.get(i), documentVisionPrompt(), apiKey, baseUrl, resolvedModel);
            if (content != null && !content.isBlank()) {
                pageContents.add("<!-- 第 " + (i + 1) + " 页 -->\n" + content.strip());
            }
        }
        String content = String.join("\n\n", pageContents).strip();
        if (content.isBlank()) {
            throw new BusinessException("视觉模型未识别出文档内容", HttpStatus.BAD_GATEWAY);
        }
        return content;
    }

    private List<String> fileToImageUrls(Path file, String extension, String documentId) throws IOException {
        Path outputDir = Paths.get("storage", "documents", "work", documentId).toAbsolutePath().normalize();
        Files.createDirectories(outputDir);

        if (IMAGE_EXTENSIONS.contains(extension)) {
            return List.of(fileToDataUrl(file, mimeType(extension)));
        }
        if ("pdf".equals(extension)) {
            return pdfToImageUrls(file);
        }
        if ("txt".equals(extension) || "md".equals(extension)) {
            return textToImageUrls(readTextFile(file));
        }
        if (OFFICE_EXTENSIONS.contains(extension)) {
            Path pdfPath = officeToPdf(file, outputDir);
            return pdfToImageUrls(pdfPath);
        }
        throw new BusinessException("不支持的文件格式：" + extension, HttpStatus.BAD_REQUEST);
    }

    private List<String> pdfToImageUrls(Path pdfPath) throws IOException {
        List<String> imageUrls = new ArrayList<>();
        try (PDDocument document = PDDocument.load(pdfPath.toFile())) {
            PDFRenderer renderer = new PDFRenderer(document);
            for (int i = 0; i < document.getNumberOfPages(); i++) {
                BufferedImage image = renderer.renderImageWithDPI(i, PDF_RENDER_DPI, ImageType.RGB);
                imageUrls.add(bufferedImageToDataUrl(image));
            }
        }
        return imageUrls;
    }

    private List<String> textToImageUrls(String text) throws IOException {
        List<String> lines = wrapTextLines(text == null ? "" : text, 42);
        if (lines.isEmpty()) {
            lines = List.of("");
        }
        int linesPerPage = 36;
        List<String> imageUrls = new ArrayList<>();
        for (int start = 0; start < lines.size(); start += linesPerPage) {
            BufferedImage image = new BufferedImage(TEXT_IMAGE_WIDTH, TEXT_IMAGE_HEIGHT, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, TEXT_IMAGE_WIDTH, TEXT_IMAGE_HEIGHT);
                graphics.setColor(new Color(17, 24, 39));
                graphics.setFont(findReadableFont(22));
                int y = 90;
                for (String line : lines.subList(start, Math.min(start + linesPerPage, lines.size()))) {
                    graphics.drawString(line, 90, y);
                    y += 34;
                }
            } finally {
                graphics.dispose();
            }
            imageUrls.add(bufferedImageToDataUrl(image));
        }
        return imageUrls;
    }

    private List<String> wrapTextLines(String text, int width) {
        List<String> lines = new ArrayList<>();
        for (String rawLine : text.replace("\r\n", "\n").split("\n", -1)) {
            if (rawLine.isBlank()) {
                lines.add("");
                continue;
            }
            String remaining = rawLine;
            while (remaining.length() > width) {
                lines.add(remaining.substring(0, width));
                remaining = remaining.substring(width);
            }
            lines.add(remaining);
        }
        return lines;
    }

    private Font findReadableFont(int size) {
        String[] candidates = {
                "C:\\Windows\\Fonts\\msyh.ttc",
                "C:\\Windows\\Fonts\\simsun.ttc",
                "C:\\Windows\\Fonts\\simhei.ttf"
        };
        for (String candidate : candidates) {
            try {
                Path path = Paths.get(candidate);
                if (Files.exists(path)) {
                    return Font.createFont(Font.TRUETYPE_FONT, path.toFile()).deriveFont((float) size);
                }
            } catch (Exception ignored) {
                // Fall back to logical fonts below.
            }
        }
        return new Font("Microsoft YaHei", Font.PLAIN, size);
    }

    private Path officeToPdf(Path inputPath, Path outputDir) {
        String command = findLibreOfficeCommand();
        ProcessBuilder processBuilder = new ProcessBuilder(
                command,
                "--headless",
                "--convert-to",
                "pdf",
                inputPath.toAbsolutePath().toString(),
                "--outdir",
                outputDir.toAbsolutePath().toString()
        );
        processBuilder.redirectErrorStream(true);
        try {
            Process process = processBuilder.start();
            boolean finished = process.waitFor(120, java.util.concurrent.TimeUnit.SECONDS);
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!finished) {
                process.destroyForcibly();
                throw new BusinessException("Office 文档转换超时，请确认 LibreOffice 可用", HttpStatus.INTERNAL_SERVER_ERROR);
            }
            if (process.exitValue() != 0) {
                throw new BusinessException("Office 文档转换失败：" + output, HttpStatus.INTERNAL_SERVER_ERROR);
            }
            Path pdfPath = outputDir.resolve(getFilenameWithoutExtension(inputPath.getFileName().toString()) + ".pdf");
            if (!Files.exists(pdfPath)) {
                throw new BusinessException("Office 文档转换失败：未生成 PDF", HttpStatus.INTERNAL_SERVER_ERROR);
            }
            return pdfPath;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("Office 文档转换失败：" + e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private String findLibreOfficeCommand() {
        List<String> candidates = new ArrayList<>();
        String envPath = System.getenv("LIBREOFFICE_PATH");
        if (envPath != null && !envPath.isBlank()) {
            candidates.add(envPath);
        }
        candidates.add("C:\\Program Files\\LibreOffice\\program\\soffice.exe");
        candidates.add("C:\\Program Files (x86)\\LibreOffice\\program\\soffice.exe");
        candidates.add("libreoffice");
        candidates.add("soffice");
        for (String candidate : candidates) {
            if (candidate.contains("\\") && Files.exists(Paths.get(candidate))) {
                return candidate;
            }
            if (!candidate.contains("\\")) {
                return candidate;
            }
        }
        throw new BusinessException("未找到 LibreOffice，无法将 Word/PPT 转换为图片", HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private String fileToDataUrl(Path file, String mimeType) throws IOException {
        return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(file));
    }

    private String bufferedImageToDataUrl(BufferedImage image) throws IOException {
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            ImageIO.write(image, "jpg", outputStream);
            return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(outputStream.toByteArray());
        }
    }

    private String mimeType(String extension) {
        return switch (extension) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            default -> "image/png";
        };
    }

    private String requireVisionConfig(String apiKey, String baseUrl, String model, String visionModel) {
        if (apiKey == null || apiKey.isBlank() || baseUrl == null || baseUrl.isBlank()) {
            throw new BusinessException("请先在设置页配置视觉模型 API Key 和 Base URL", HttpStatus.BAD_REQUEST);
        }
        String resolvedModel = visionModel != null && !visionModel.isBlank() ? visionModel : model;
        if (resolvedModel == null || resolvedModel.isBlank()) {
            throw new BusinessException("请先在设置页配置视觉模型名称", HttpStatus.BAD_REQUEST);
        }
        return resolvedModel.strip();
    }

    private String callVisionModel(String imageUrl, String prompt, String apiKey, String baseUrl, String model) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(apiKey);
            if (baseUrl.toLowerCase().contains("xiaomimimo.com")) {
                headers.set("api-key", apiKey);
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("messages", List.of(Map.of(
                    "role", "user",
                    "content", List.of(
                            Map.of("type", "image_url", "image_url", Map.of("url", imageUrl)),
                            Map.of("type", "text", "text", prompt)
                    )
            )));
            payload.put("temperature", 0.1);

            ResponseEntity<String> response = restTemplate.exchange(
                    chatCompletionsUrl(baseUrl),
                    HttpMethod.POST,
                    new HttpEntity<>(payload, headers),
                    String.class
            );
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                throw new BusinessException("视觉模型返回异常：" + response.getStatusCode(), HttpStatus.BAD_GATEWAY);
            }
            JsonNode data = objectMapper.readTree(response.getBody());
            String content = data.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) {
                throw new BusinessException("视觉模型返回内容为空", HttpStatus.BAD_GATEWAY);
            }
            return content.strip();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("视觉模型请求失败：" + e.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    private String chatCompletionsUrl(String baseUrl) {
        String url = baseUrl.strip().replaceAll("[/} \\t\\r\\n]+$", "");
        if (url.endsWith("/chat/completions")) {
            return url;
        }
        return url + "/chat/completions";
    }

    private String documentVisionPrompt() {
        return """
                你是一个专业的文档 OCR 识别引擎。请精确识别图片中的所有文字内容，并以 Markdown 格式输出。

                基本原则：
                - 忠实还原原文，不得添加、遗漏或改写任何内容
                - 保持原文语言和表述风格
                - 只输出识别后的文档正文，不要添加解释、总结或额外说明

                标题与段落：
                - 根据字体大小和层级，使用对应的 Markdown 标题符号：#、##、###
                - 段落之间用空行分隔
                - 保留原文换行和段落结构

                列表：
                - 有序列表使用 1. 2. 3. 格式
                - 无序列表使用 - 格式
                - 保持列表缩进层级关系

                表格：
                - 必须使用 Markdown 表格语法，用 | 分隔每一列，用 |---| 分隔表头和表体
                - 每一行必须包含与表头相同数量的列，缺失列用空单元格补齐
                - 合并单元格的标题需要在对应行重复填写
                - 数字、金额、日期等关键数据必须准确识别

                特殊内容：
                - 页眉、页脚、页码等排版元素忽略不输出
                - 印章、签名等非文字内容忽略
                - 公式和特殊符号尽量用文本表示
                """.strip();
    }

    private String inferTitle(String filename, String content) {
        if (content != null) {
            for (String line : content.split("\\R")) {
                String stripped = line.strip();
                if (stripped.startsWith("#")) {
                    String title = stripped.replaceFirst("^#+", "").strip();
                    if (!title.isBlank()) {
                        return title;
                    }
                }
            }
        }
        return getFilenameWithoutExtension(filename);
    }

    private String readTextFile(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private String readDocxFile(Path file) throws IOException {
        try (ZipFile zipFile = new ZipFile(file.toFile())) {
            ZipEntry entry = zipFile.getEntry("word/document.xml");
            if (entry == null) {
                throw new IOException("DOCX 内容文件不存在");
            }
            String xml = new String(zipFile.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
            return xml
                    .replaceAll("<w:tab\\s*/>", "\t")
                    .replaceAll("</w:p>", "\n\n")
                    .replaceAll("<[^>]+>", "")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&amp;", "&")
                    .replace("&quot;", "\"")
                    .replace("&apos;", "'")
                    .replaceAll("\\n{3,}", "\n\n")
                    .trim();
        }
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
