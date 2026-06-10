package com.writerhub.controller;

import com.writerhub.dto.request.TranslationRequest;
import com.writerhub.dto.response.TranslationResponse;
import com.writerhub.service.TranslationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/translation")
public class TranslationController {

    private final TranslationService translationService;

    public TranslationController(TranslationService translationService) {
        this.translationService = translationService;
    }

    @PostMapping
    public ResponseEntity<TranslationResponse> translate(@Valid @RequestBody TranslationRequest request) {
        return ResponseEntity.ok(translationService.translate(request));
    }

    @PostMapping("/stream")
    public SseEmitter translateStream(@Valid @RequestBody TranslationRequest request) {
        return translationService.translateStream(request);
    }

    @GetMapping("/languages")
    public ResponseEntity<List<Map<String, String>>> getSupportedLanguages() {
        return ResponseEntity.ok(translationService.getSupportedLanguages());
    }
}
