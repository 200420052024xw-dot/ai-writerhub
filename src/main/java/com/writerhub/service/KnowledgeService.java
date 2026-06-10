package com.writerhub.service;

import com.writerhub.entity.KnowledgeConversation;
import com.writerhub.exception.ResourceNotFoundException;
import com.writerhub.repository.KnowledgeConversationRepository;
import com.writerhub.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class KnowledgeService {

    private final KnowledgeConversationRepository repository;

    public KnowledgeService(KnowledgeConversationRepository repository) {
        this.repository = repository;
    }

    public List<Map<String, Object>> listConversations() {
        String userId = getCurrentUserId();
        List<KnowledgeConversation> conversations = repository.findByUserIdOrderByUpdatedAtDesc(userId);
        return conversations.stream().map(this::toMap).toList();
    }

    @Transactional
    public Map<String, Object> createConversation(Map<String, Object> body) {
        String userId = getCurrentUserId();
        String id = UUID.randomUUID().toString().replace("-", "");

        KnowledgeConversation conv = KnowledgeConversation.builder()
                .id(id)
                .userId(userId)
                .title((String) body.getOrDefault("title", "新对话"))
                .documentIdsJson(toJson(body.get("document_ids")))
                .messagesJson(toJson(body.get("messages")))
                .searchResultsJson(toJson(body.get("search_results")))
                .turnSearchResultsJson(toJson(body.get("turn_search_results")))
                .build();

        repository.save(conv);
        return toMap(conv);
    }

    @Transactional
    public Map<String, Object> updateConversation(String conversationId, Map<String, Object> body) {
        KnowledgeConversation conv = getAndVerify(conversationId);

        if (body.containsKey("title")) conv.setTitle((String) body.get("title"));
        if (body.containsKey("document_ids")) conv.setDocumentIdsJson(toJson(body.get("document_ids")));
        if (body.containsKey("messages")) conv.setMessagesJson(toJson(body.get("messages")));
        if (body.containsKey("search_results")) conv.setSearchResultsJson(toJson(body.get("search_results")));
        if (body.containsKey("turn_search_results")) conv.setTurnSearchResultsJson(toJson(body.get("turn_search_results")));

        repository.save(conv);
        return toMap(conv);
    }

    @Transactional
    public Map<String, Object> renameConversation(String conversationId, String title) {
        KnowledgeConversation conv = getAndVerify(conversationId);
        conv.setTitle(title);
        repository.save(conv);
        return toMap(conv);
    }

    @Transactional
    public void deleteConversation(String conversationId) {
        KnowledgeConversation conv = getAndVerify(conversationId);
        repository.delete(conv);
    }

    private KnowledgeConversation getAndVerify(String conversationId) {
        KnowledgeConversation conv = repository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("对话不存在"));
        String userId = getCurrentUserId();
        if (!conv.getUserId().equals(userId)) {
            throw new ResourceNotFoundException("对话不存在");
        }
        return conv;
    }

    private String getCurrentUserId() {
        String userId = UserContext.getUserId();
        if (userId == null) {
            throw new com.writerhub.exception.BusinessException("未登录",
                    org.springframework.http.HttpStatus.UNAUTHORIZED);
        }
        return userId;
    }

    private Map<String, Object> toMap(KnowledgeConversation conv) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", conv.getId());
        map.put("title", conv.getTitle());
        map.put("document_ids", parseJsonList(conv.getDocumentIdsJson()));
        map.put("messages", parseJsonList(conv.getMessagesJson()));
        map.put("search_results", parseJsonList(conv.getSearchResultsJson()));
        map.put("turn_search_results", parseJsonList(conv.getTurnSearchResultsJson()));
        map.put("created_at", conv.getCreatedAt() != null ? conv.getCreatedAt().toString() : null);
        map.put("updated_at", conv.getUpdatedAt() != null ? conv.getUpdatedAt().toString() : null);
        return map;
    }

    private String toJson(Object obj) {
        if (obj == null) return "[]";
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    private Object parseJsonList(String json) {
        if (json == null || json.isEmpty()) return List.of();
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(json, List.class);
        } catch (Exception e) {
            return List.of();
        }
    }
}
