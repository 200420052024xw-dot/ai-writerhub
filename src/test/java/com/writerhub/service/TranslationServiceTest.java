package com.writerhub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.writerhub.dto.request.TranslationRequest;
import com.writerhub.dto.response.TranslationResponse;
import com.writerhub.exception.BusinessException;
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

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TranslationServiceTest {

    @Mock
    private RestTemplate restTemplate;

    @Mock
    private ObjectMapper objectMapper;

    private TranslationService translationService;

    @BeforeEach
    void setUp() {
        translationService = new TranslationService(restTemplate, objectMapper);
        UserContext.setUserId("user123");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private TranslationRequest.TranslationRequestBuilder<?, ?> baseRequest() {
        return TranslationRequest.builder()
                .apiKey("test-api-key")
                .baseUrl("https://api.openai.com/v1");
    }

    @Test
    void translate_Success() {
        TranslationRequest request = baseRequest()
                .text("Hello World")
                .sourceLang("en")
                .targetLang("zh")
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"你好世界"}}]}
                """;

        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        TranslationResponse response = translationService.translate(request);

        assertNotNull(response);
        assertEquals("你好世界", response.getTranslatedText());
        assertEquals("en", response.getSourceLang());
        assertEquals("zh", response.getTargetLang());
    }

    @Test
    void translate_EmptyText_ThrowsException() {
        TranslationRequest request = baseRequest()
                .text("")
                .sourceLang("en")
                .targetLang("zh")
                .build();

        assertThrows(BusinessException.class, () -> translationService.translate(request));
    }

    @Test
    void translate_UnsupportedSourceLang_ThrowsException() {
        TranslationRequest request = baseRequest()
                .text("Hello")
                .sourceLang("xx")
                .targetLang("zh")
                .build();

        assertThrows(BusinessException.class, () -> translationService.translate(request));
    }

    @Test
    void translate_UnsupportedTargetLang_ThrowsException() {
        TranslationRequest request = baseRequest()
                .text("Hello")
                .sourceLang("en")
                .targetLang("xx")
                .build();

        assertThrows(BusinessException.class, () -> translationService.translate(request));
    }

    @Test
    void translate_TextTooLong_ThrowsException() {
        String longText = "a".repeat(5001);
        TranslationRequest request = baseRequest()
                .text(longText)
                .sourceLang("en")
                .targetLang("zh")
                .build();

        assertThrows(BusinessException.class, () -> translationService.translate(request));
    }

    @Test
    void translate_AutoSourceLang_Success() {
        TranslationRequest request = baseRequest()
                .text("Hello World")
                .sourceLang("auto")
                .targetLang("zh")
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"你好世界"}}]}
                """;

        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        TranslationResponse response = translationService.translate(request);

        assertNotNull(response);
        assertEquals("auto", response.getSourceLang());
    }

    @Test
    void translate_ApiError_ThrowsException() {
        TranslationRequest request = baseRequest()
                .text("Hello")
                .sourceLang("en")
                .targetLang("zh")
                .build();

        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenThrow(new RuntimeException("API Error"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> translationService.translate(request));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getHttpStatus());
    }

    @Test
    void getSupportedLanguages_Success() {
        List<Map<String, String>> languages = translationService.getSupportedLanguages();

        assertNotNull(languages);
        assertFalse(languages.isEmpty());
        assertTrue(languages.stream().anyMatch(m -> "zh".equals(m.get("code"))));
        assertTrue(languages.stream().anyMatch(m -> "en".equals(m.get("code"))));
    }

    @Test
    void translateStream_ReturnsSseEmitter() {
        TranslationRequest request = baseRequest()
                .text("Hello")
                .sourceLang("en")
                .targetLang("zh")
                .build();

        var emitter = translationService.translateStream(request);

        assertNotNull(emitter);
    }

    @Test
    void translate_DefaultModel_Success() {
        TranslationRequest request = baseRequest()
                .text("Hello")
                .sourceLang("en")
                .targetLang("zh")
                .model("default")
                .build();

        String apiResponse = """
                {"choices":[{"message":{"content":"你好"}}]}
                """;

        when(restTemplate.exchange(anyString(), any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(apiResponse));

        try {
            var mapper = new ObjectMapper();
            when(objectMapper.readTree(anyString())).thenReturn(mapper.readTree(apiResponse));
        } catch (Exception e) {
            fail("Setup failed", e);
        }

        TranslationResponse response = translationService.translate(request);
        assertEquals("gpt-3.5-turbo", response.getModel());
    }
}
