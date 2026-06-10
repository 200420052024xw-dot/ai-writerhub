
package com.writerhub.util;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;

@Component
public class SessionUtil {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long SESSION_TTL_DAYS = 7;
    private static final long SESSION_TTL_SECONDS = SESSION_TTL_DAYS * 86400;

    public String generateSessionToken() {
        byte[] randomBytes = new byte[48];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    public String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) {
                    hexString.append('0');
                }
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not found", e);
        }
    }

    public LocalDateTime calculateExpiryDate() {
        return LocalDateTime.ofInstant(
                Instant.ofEpochMilli(System.currentTimeMillis() + SESSION_TTL_SECONDS * 1000),
                ZoneId.systemDefault()
        );
    }

    public long getSessionMaxAgeSeconds() {
        return SESSION_TTL_SECONDS;
    }

    public long getSessionTtlDays() {
        return SESSION_TTL_DAYS;
    }
}
