package com.writerhub.service;

import com.writerhub.dto.request.ChatRequest;
import com.writerhub.dto.response.ChatMessageResponse;
import com.writerhub.dto.response.ChatHistoryResponse;
import com.writerhub.entity.ChatMessage;
import com.writerhub.exception.BusinessException;
import com.writerhub.repository.ChatMessageRepository;
import com.writerhub.security.UserContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ChatHistoryService {

    private final ChatMessageRepository chatMessageRepository;

    public ChatHistoryService(ChatMessageRepository chatMessageRepository) {
        this.chatMessageRepository = chatMessageRepository;
    }

    private String getCurrentUserId() {
        String userId = UserContext.getUserId();
        if (userId == null) {
            throw new BusinessException("未登录", HttpStatus.UNAUTHORIZED);
        }
        return userId;
    }

    @Transactional
    public ChatMessageResponse saveMessage(String userId, String role, String content, String documentId, String model) {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID().toString().replace("-", ""))
                .userId(userId)
                .role(role)
                .content(content)
                .documentId(documentId)
                .model(model)
                .build();

        ChatMessage saved = chatMessageRepository.save(message);
        return toChatMessageResponse(saved);
    }

    public ChatHistoryResponse getChatHistory(String documentId) {
        String userId = getCurrentUserId();
        List<ChatMessage> messages;

        if (documentId != null && !documentId.isBlank()) {
            messages = chatMessageRepository.findByUserIdAndDocumentIdOrderByCreatedAtAsc(userId, documentId);
        } else {
            messages = chatMessageRepository.findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc(userId);
        }

        List<ChatMessageResponse> responses = messages.stream()
                .map(this::toChatMessageResponse)
                .collect(Collectors.toList());

        return ChatHistoryResponse.builder().messages(responses).build();
    }

    public ChatHistoryResponse getAllChatHistory() {
        String userId = getCurrentUserId();
        List<ChatMessage> messages = chatMessageRepository.findByUserIdOrderByCreatedAtAsc(userId);

        List<ChatMessageResponse> responses = messages.stream()
                .map(this::toChatMessageResponse)
                .collect(Collectors.toList());

        return ChatHistoryResponse.builder().messages(responses).build();
    }

    @Transactional
    public void deleteChatHistory(String documentId) {
        String userId = getCurrentUserId();

        if (documentId != null && !documentId.isBlank()) {
            chatMessageRepository.deleteByUserIdAndDocumentId(userId, documentId);
        } else {
            chatMessageRepository.deleteByUserId(userId);
        }
    }

    private ChatMessageResponse toChatMessageResponse(ChatMessage message) {
        return ChatMessageResponse.builder()
                .id(message.getId())
                .role(message.getRole())
                .content(message.getContent())
                .documentId(message.getDocumentId())
                .model(message.getModel())
                .createdAt(message.getCreatedAt())
                .build();
    }
}
