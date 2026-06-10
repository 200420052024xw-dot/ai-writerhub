package com.writerhub.controller;

import com.writerhub.dto.response.ChatHistoryResponse;
import com.writerhub.service.ChatHistoryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/chat")
public class ChatHistoryController {

    private final ChatHistoryService chatHistoryService;

    public ChatHistoryController(ChatHistoryService chatHistoryService) {
        this.chatHistoryService = chatHistoryService;
    }

    @GetMapping
    public ResponseEntity<ChatHistoryResponse> getChatHistory(
            @RequestParam(required = false) String documentId) {
        return ResponseEntity.ok(chatHistoryService.getChatHistory(documentId));
    }

    @GetMapping("/all")
    public ResponseEntity<ChatHistoryResponse> getAllChatHistory() {
        return ResponseEntity.ok(chatHistoryService.getAllChatHistory());
    }

    @DeleteMapping
    public ResponseEntity<Map<String, Boolean>> deleteChatHistory(
            @RequestParam(required = false) String documentId) {
        chatHistoryService.deleteChatHistory(documentId);
        return ResponseEntity.ok(Map.of("ok", true));
    }
}
