
package com.writerhub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.writerhub.dto.request.DocumentCreateRequest;
import com.writerhub.dto.request.DocumentParagraphsUpdateRequest.DocumentParagraphInput;
import com.writerhub.dto.response.DocumentDetail;
import com.writerhub.dto.response.DocumentSummary;
import com.writerhub.entity.Document;
import com.writerhub.entity.DocumentParagraph;
import com.writerhub.exception.ResourceNotFoundException;
import com.writerhub.repository.DocumentParagraphRepository;
import com.writerhub.repository.DocumentRepository;
import com.writerhub.security.UserContext;
import com.writerhub.util.ContentHashUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DocumentServiceTest {

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private DocumentParagraphRepository paragraphRepository;

    @Mock
    private ContentHashUtil contentHashUtil;

    @Mock
    private ObjectMapper objectMapper;

    private DocumentService documentService;

    @BeforeEach
    void setUp() {
        documentService = new DocumentService(documentRepository, paragraphRepository, contentHashUtil, objectMapper);
        UserContext.setUserId("user123");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void createDocument_Success() {
        DocumentCreateRequest request = DocumentCreateRequest.builder()
                .title("Test Document")
                .content("# Title\n\nThis is a paragraph")
                .build();

        when(contentHashUtil.hash(anyString())).thenReturn("hash123");
        when(documentRepository.save(any(Document.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(documentRepository.findByIdAndUserIdAndDeletedAtIsNull(anyString(), eq("user123"))).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> documentService.createDocument(request));
        verify(documentRepository).save(any(Document.class));
    }

    @Test
    void getDocument_Exists_Success() {
        Document document = Document.builder()
                .id("doc123")
                .userId("user123")
                .title("Test Document")
                .content("content")
                .contentHash("hash123")
                .ragStatus("not_indexed")
                .language("zh")
                .lastSavedAt(LocalDateTime.now())
                .glossaryJson("[]")
                .build();

        when(documentRepository.findByIdAndUserIdAndDeletedAtIsNull("doc123", "user123")).thenReturn(Optional.of(document));
        when(paragraphRepository.findByDocumentIdOrderByParagraphIndexAsc("doc123")).thenReturn(new ArrayList<>());

        DocumentDetail result = documentService.getDocument("doc123");

        assertNotNull(result);
        assertEquals("doc123", result.getId());
        assertEquals("Test Document", result.getTitle());
    }

    @Test
    void getDocument_NotExists_ThrowsException() {
        when(documentRepository.findByIdAndUserIdAndDeletedAtIsNull("doc123", "user123")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> documentService.getDocument("doc123"));
    }

    @Test
    void updateDocumentParagraphs_Success() {
        Document document = Document.builder()
                .id("doc123")
                .userId("user123")
                .title("Test Document")
                .content("content")
                .contentHash("hash123")
                .ragStatus("not_indexed")
                .language("zh")
                .lastSavedAt(LocalDateTime.now())
                .glossaryJson("[]")
                .build();

        List<DocumentParagraphInput> paragraphs = List.of(
                DocumentParagraphInput.builder().type("title").level(0).content("New Title").build(),
                DocumentParagraphInput.builder().type("paragraph").level(0).content("New content").build()
        );

        when(documentRepository.findByIdAndUserIdAndDeletedAtIsNull("doc123", "user123")).thenReturn(Optional.of(document));
        when(contentHashUtil.hash(anyString())).thenReturn("newhash");
        when(documentRepository.save(any(Document.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(paragraphRepository.findByDocumentIdOrderByParagraphIndexAsc("doc123")).thenReturn(new ArrayList<>());

        assertDoesNotThrow(() -> documentService.updateDocumentParagraphs("doc123", paragraphs));
        verify(documentRepository).save(any(Document.class));
    }

    @Test
    void listDocuments_Success() {
        Document document = Document.builder()
                .id("doc123")
                .userId("user123")
                .title("Test Document")
                .content("content")
                .contentHash("hash123")
                .ragStatus("not_indexed")
                .language("zh")
                .lastSavedAt(LocalDateTime.now())
                .glossaryJson("[]")
                .build();

        when(documentRepository.findByUserIdAndDeletedAtIsNullOrderByLastSavedAtDesc("user123")).thenReturn(List.of(document));

        List<DocumentSummary> result = documentService.listDocuments();

        assertFalse(result.isEmpty());
        assertEquals(1, result.size());
        assertEquals("doc123", result.get(0).getId());
        assertEquals("Test Document", result.get(0).getTitle());
    }
}
