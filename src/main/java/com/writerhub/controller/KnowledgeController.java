package com.writerhub.controller;

import com.writerhub.service.KnowledgeService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/knowledge/conversations")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;

    public KnowledgeController(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list() {
        List<Map<String, Object>> conversations = knowledgeService.listConversations();
        return ResponseEntity.ok(Map.of("conversations", conversations));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        Map<String, Object> conversation = knowledgeService.createConversation(body);
        return ResponseEntity.ok(conversation);
    }

    @PutMapping("/{conversationId}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable String conversationId,
                                                       @RequestBody Map<String, Object> body) {
        Map<String, Object> conversation = knowledgeService.updateConversation(conversationId, body);
        return ResponseEntity.ok(conversation);
    }

    @PatchMapping("/{conversationId}")
    public ResponseEntity<Map<String, Object>> rename(@PathVariable String conversationId,
                                                       @RequestBody Map<String, Object> body) {
        String title = (String) body.get("title");
        Map<String, Object> conversation = knowledgeService.renameConversation(conversationId, title);
        return ResponseEntity.ok(conversation);
    }

    @DeleteMapping("/{conversationId}")
    public ResponseEntity<Void> delete(@PathVariable String conversationId) {
        knowledgeService.deleteConversation(conversationId);
        return ResponseEntity.ok().build();
    }
}
