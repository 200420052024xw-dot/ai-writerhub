package com.writerhub.controller;

import com.writerhub.dto.request.AssistantRequest;
import com.writerhub.dto.response.AssistantResponse;
import com.writerhub.service.AssistantService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/assistant")
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @PostMapping("/ask")
    public ResponseEntity<AssistantResponse> ask(@Valid @RequestBody AssistantRequest request) {
        return ResponseEntity.ok(assistantService.ask(request));
    }

    @PostMapping("/ask/stream")
    public SseEmitter askStream(@Valid @RequestBody AssistantRequest request) {
        return assistantService.askStream(request);
    }

    @GetMapping("/models")
    public ResponseEntity<List<Map<String, String>>> getSupportedModels() {
        return ResponseEntity.ok(assistantService.getSupportedModels());
    }
}
