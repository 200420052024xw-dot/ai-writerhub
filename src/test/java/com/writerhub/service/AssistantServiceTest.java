package com.writerhub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.writerhub.dto.request.AssistantRequest;
import com.writerhub.dto.response.AssistantResponse;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AssistantServiceTest {

    @Mock
    private RestTemplate restTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    private AssistantService assistantService;

    @BeforeEach
    void setUp() {
        assistantService = new AssistantService(restTemplate, objectMapper, chatMessageRepository);
        UserContext.setUserId("user123");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private AssistantRequest.AssistantRequestBuilder<?, ?> baseRequest() {
        return AssistantRequest.builder()
                .apiKey("test-api-key")
                .baseUrl("https://api.openai.com/v1");
    }

    @Test
    void ask_Success() {
        AssistantRequest request = baseRequest()
                .question("什么是AI？")
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"AI是人工智能的缩写"}}]}
                """;

        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(new ArrayList<>());
        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        AssistantResponse response = assistantService.ask(request);

        assertNotNull(response);
        assertEquals("AI是人工智能的缩写", response.getAnswer());
        assertEquals("gpt-3.5-turbo", response.getModel());
        verify(chatMessageRepository, times(2)).save(any(ChatMessage.class));
    }

    @Test
    void ask_WithDocumentId_Success() {
        AssistantRequest request = baseRequest()
                .question("总结这篇文档")
                .documentId("doc123")
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"文档总结内容"}}]}
                """;

        when(chatMessageRepository.findByUserIdAndDocumentIdOrderByCreatedAtAsc("user123", "doc123"))
                .thenReturn(new ArrayList<>());
        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        AssistantResponse response = assistantService.ask(request);

        assertNotNull(response);
        assertEquals("文档总结内容", response.getAnswer());
    }

    @Test
    void ask_WithContextHistory_Success() {
        AssistantRequest request = baseRequest()
                .question("详细说明")
                .build();

        ChatMessage historyMsg = ChatMessage.builder()
                .id("msg1")
                .userId("user123")
                .role("user")
                .content("什么是AI？")
                .createdAt(LocalDateTime.now())
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"详细说明内容"}}]}
                """;

        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(List.of(historyMsg));
        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        AssistantResponse response = assistantService.ask(request);

        assertNotNull(response);
    }

    @Test
    void ask_ApiError_ThrowsException() {
        AssistantRequest request = baseRequest()
                .question("Hello")
                .build();

        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(new ArrayList<>());
        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenThrow(new RuntimeException("API Error"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> assistantService.ask(request));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getHttpStatus());
    }

    @Test
    void ask_UnsupportedModel_ThrowsException() {
        AssistantRequest request = baseRequest()
                .question("Hello")
                .model("unsupported-model")
                .build();

        BusinessException ex = assertThrows(BusinessException.class,
                () -> assistantService.ask(request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
    }

    @Test
    void ask_NotAuthenticated_ThrowsException() {
        UserContext.clear();

        AssistantRequest request = baseRequest()
                .question("Hello")
                .build();

        assertThrows(BusinessException.class, () -> assistantService.ask(request));
    }

    @Test
    void getSupportedModels_Success() {
        var models = assistantService.getSupportedModels();

        assertNotNull(models);
        assertFalse(models.isEmpty());
        assertTrue(models.stream().anyMatch(m -> "default".equals(m.get("id"))));
        assertTrue(models.stream().anyMatch(m -> "gpt-4".equals(m.get("id"))));
    }

    @Test
    void askStream_ReturnsSseEmitter() {
        AssistantRequest request = baseRequest()
                .question("Hello")
                .build();

        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(new ArrayList<>());

        var emitter = assistantService.askStream(request);

        assertNotNull(emitter);
    }

    @Test
    void ask_DefaultModel_Success() {
        AssistantRequest request = baseRequest()
                .question("Hello")
                .model("default")
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"Hi"}}]}
                """;

        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(new ArrayList<>());
        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        AssistantResponse response = assistantService.ask(request);
        assertEquals("gpt-3.5-turbo", response.getModel());
    }

    @Test
    void ask_WithExtraContext_Success() {
        AssistantRequest request = baseRequest()
                .question("解释这段内容")
                .context("这是一段参考文本内容")
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"解释内容"}}]}
                """;

        when(chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc("user123"))
                .thenReturn(new ArrayList<>());
        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        AssistantResponse response = assistantService.ask(request);
        assertNotNull(response);
    }
}
