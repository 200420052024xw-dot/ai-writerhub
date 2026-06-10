package com.writerhub.repository;

import com.writerhub.entity.KnowledgeConversation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface KnowledgeConversationRepository extends JpaRepository<KnowledgeConversation, String> {
    List<KnowledgeConversation> findByUserIdOrderByUpdatedAtDesc(String userId);
}
