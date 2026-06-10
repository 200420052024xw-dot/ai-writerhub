package com.writerhub.service;

import com.writerhub.dto.response.ChatHistoryResponse;
import com.writerhub.dto.response.ChatMessageResponse;
import com.writerhub.entity.ChatMessage;
import com.writerhub.exception.BusinessException;
import com.writerhub.repository.ChatMessageRepository;
import com.writerhub.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatHistoryServiceTest {

    @Mock
    private ChatMessageRepository chatMessageRepository;

    private ChatHistoryService chatHistoryService;

    @BeforeEach
    void setUp() {
        chatHistoryService = new ChatHistoryService(chatMessageRepository);
        UserContext.setUserId("user123");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void saveMessage_Success() {
        ChatMessage saved = ChatMessage.builder()
                .id("msg123")
                .userId("user123")
                .role("user")
                .content("Hello")
                .documentId("doc123")
                .model("gpt-3.5-turbo")
                .createdAt(LocalDateTime.now())
                .build();

        when(chatMessageRepository.save(any(ChatMessage.class))).thenReturn(saved);

        ChatMessageResponse response = chatHistoryService.saveMessage("user123", "user", "Hello", "doc123", "gpt-3.5-turbo");

        assertNotNull(response);
        assertEquals("user", response.getRole());
        assertEquals("Hello", response.getContent());
        verify(chatMessageRepository).save(any(ChatMessage.class));
    }

    @Test
    void getChatHistory_WithDocumentId_Success() {
        ChatMessage msg = ChatMessage.builder()
                .id("msg123")
                .userId("user123")
                .role("user")
                .content("Hello")
                .documentId("doc123")
                .createdAt(LocalDateTime.now())
                .build();

        when(chatMessageRepository.findByUserIdAndDocumentIdOrderByCreatedAtAsc("user123", "doc123"))
                .thenReturn(List.of(msg));

        ChatHistoryResponse response = chatHistoryService.getChatHistory("doc123");

        assertNotNull(response);
        assertEquals(1, response.getMessages().size());
        assertEquals("Hello", response.getMessages().get(0).getContent());
    }

    @Test
    void getChatHistory_WithoutDocumentId_Success() {
        ChatMessage msg = ChatMessage.builder()
                .id("msg123")
                .userId("user123")
                .role("user")
                .content("Hello")
                .createdAt(LocalDateTime.now())
                .build();

        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(List.of(msg));

        ChatHistoryResponse response = chatHistoryService.getChatHistory(null);

        assertNotNull(response);
        assertEquals(1, response.getMessages().size());
    }

    @Test
    void getAllChatHistory_Success() {
        ChatMessage msg1 = ChatMessage.builder()
                .id("msg1")
                .userId("user123")
                .role("user")
                .content("Hello")
                .createdAt(LocalDateTime.now())
                .build();
        ChatMessage msg2 = ChatMessage.builder()
                .id("msg2")
                .userId("user123")
                .role("assistant")
                .content("Hi there")
                .documentId("doc123")
                .createdAt(LocalDateTime.now())
                .build();

        when(chatMessageRepository.findByUserIdOrderByCreatedAtAsc("user123"))
                .thenReturn(List.of(msg1, msg2));

        ChatHistoryResponse response = chatHistoryService.getAllChatHistory();

        assertNotNull(response);
        assertEquals(2, response.getMessages().size());
    }

    @Test
    void deleteChatHistory_WithDocumentId_Success() {
        chatHistoryService.deleteChatHistory("doc123");

        verify(chatMessageRepository).deleteByUserIdAndDocumentId("user123", "doc123");
    }

    @Test
    void deleteChatHistory_WithoutDocumentId_Success() {
        chatHistoryService.deleteChatHistory(null);

        verify(chatMessageRepository).deleteByUserId("user123");
    }

    @Test
    void getChatHistory_NotAuthenticated_ThrowsException() {
        UserContext.clear();

        assertThrows(BusinessException.class, () -> chatHistoryService.getChatHistory(null));
    }

    @Test
    void getChatHistory_EmptyResult_Success() {
        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(List.of());

        ChatHistoryResponse response = chatHistoryService.getChatHistory(null);

        assertNotNull(response);
        assertTrue(response.getMessages().isEmpty());
    }

    @Test
    void saveMessage_AssistantRole_Success() {
        ChatMessage saved = ChatMessage.builder()
                .id("msg456")
                .userId("user123")
                .role("assistant")
                .content("AI response")
                .documentId("doc123")
                .model("gpt-4")
                .createdAt(LocalDateTime.now())
                .build();

        when(chatMessageRepository.save(any(ChatMessage.class))).thenReturn(saved);

        ChatMessageResponse response = chatHistoryService.saveMessage("user123", "assistant", "AI response", "doc123", "gpt-4");

        assertEquals("assistant", response.getRole());
        assertEquals("AI response", response.getContent());
        assertEquals("gpt-4", response.getModel());
    }
}
