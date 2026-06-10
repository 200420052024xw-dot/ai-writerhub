package com.writerhub.repository;

import com.writerhub.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessage, String> {

    List<ChatMessage> findByUserIdOrderByCreatedAtAsc(String userId);

    List<ChatMessage> findByUserIdAndDocumentIdOrderByCreatedAtAsc(String userId, String documentId);

    List<ChatMessage> findByUserIdAndDocumentIdIsNullOrderByCreatedAtAsc(String userId);

    void deleteByUserId(String userId);

    void deleteByUserIdAndDocumentId(String userId, String documentId);

    void deleteByDocumentId(String documentId);
}
