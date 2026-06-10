
package com.writerhub.repository;

import com.writerhub.entity.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface UserSessionRepository extends JpaRepository<UserSession, String> {
    List<UserSession> findByUserId(String userId);
    void deleteByExpiresAtBefore(LocalDateTime dateTime);
    void deleteByUserId(String userId);
}
