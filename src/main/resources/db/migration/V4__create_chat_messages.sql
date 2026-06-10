-- Phase 3: Translation, Chat History and AI Assistant tables

CREATE TABLE IF NOT EXISTS chat_messages (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    document_id VARCHAR(64) DEFAULT NULL,
    role VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    model VARCHAR(64) DEFAULT NULL,
    created_at DATETIME NOT NULL,
    INDEX idx_chat_messages_user_id (user_id),
    INDEX idx_chat_messages_document_id (document_id),
    INDEX idx_chat_messages_user_created (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
