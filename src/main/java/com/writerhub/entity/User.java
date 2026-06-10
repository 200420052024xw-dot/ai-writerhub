
package com.writerhub.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "users", indexes = {
    @Index(name = "uq_users_username_normalized", columnList = "username_normalized", unique = true),
    @Index(name = "uq_users_email", columnList = "email", unique = true)
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "username", length = 24, nullable = false)
    private String username;

    @Column(name = "username_normalized", length = 24, nullable = false)
    private String usernameNormalized;

    @Column(name = "nickname", length = 32, nullable = false)
    private String nickname;

    @Column(name = "email", length = 191)
    private String email;

    @Column(name = "password_hash", length = 255, nullable = false)
    private String passwordHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (usernameNormalized == null && username != null) {
            usernameNormalized = username.toLowerCase();
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
