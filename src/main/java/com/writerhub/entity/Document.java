
package com.writerhub.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "documents", indexes = {
    @Index(name = "idx_documents_user_id", columnList = "user_id"),
    @Index(name = "idx_documents_list", columnList = "user_id, deleted_at, last_saved_at")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Document {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "user_id", length = 64, nullable = false)
    private String userId;

    @Column(name = "title", nullable = false, columnDefinition = "TEXT")
    private String title;

    @Column(name = "content", nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "content_hash", length = 128, nullable = false)
    private String contentHash;

    @Column(name = "rag_status", length = 32, nullable = false)
    private String ragStatus;

    @Column(name = "language", length = 8, nullable = false)
    @Builder.Default
    private String language = "zh";

    @Column(name = "last_saved_at", nullable = false)
    private LocalDateTime lastSavedAt;

    @Column(name = "last_indexed_at")
    private LocalDateTime lastIndexedAt;

    @Column(name = "glossary_json", nullable = false, columnDefinition = "TEXT")
    private String glossaryJson;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @PrePersist
    protected void onCreate() {
        lastSavedAt = LocalDateTime.now();
        if (ragStatus == null) {
            ragStatus = "not_indexed";
        }
        if (language == null) {
            language = "zh";
        }
        if (glossaryJson == null) {
            glossaryJson = "[]";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        lastSavedAt = LocalDateTime.now();
    }
}
