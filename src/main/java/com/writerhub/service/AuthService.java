
package com.writerhub.service;

import com.writerhub.dto.request.LoginRequest;
import com.writerhub.dto.request.RegisterRequest;
import com.writerhub.dto.response.UserResponse;
import com.writerhub.entity.User;
import com.writerhub.entity.UserSession;
import com.writerhub.exception.BusinessException;
import com.writerhub.exception.ResourceNotFoundException;
import com.writerhub.repository.UserRepository;
import com.writerhub.repository.UserSessionRepository;
import com.writerhub.util.SessionUtil;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final UserSessionRepository userSessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final SessionUtil sessionUtil;

    public AuthService(UserRepository userRepository, UserSessionRepository userSessionRepository,
                       PasswordEncoder passwordEncoder, SessionUtil sessionUtil) {
        this.userRepository = userRepository;
        this.userSessionRepository = userSessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessionUtil = sessionUtil;
    }

    @Transactional
    public AuthResult register(RegisterRequest request) {
        if (userRepository.existsByUsernameNormalized(request.getUsername().toLowerCase())) {
            throw new BusinessException("用户名已存在", HttpStatus.CONFLICT);
        }

        if (request.getEmail() != null && !request.getEmail().isEmpty() && userRepository.existsByEmail(request.getEmail())) {
            throw new BusinessException("邮箱已被使用", HttpStatus.CONFLICT);
        }

        String userId = UUID.randomUUID().toString().replace("-", "");
        User user = User.builder()
                .id(userId)
                .username(request.getUsername())
                .usernameNormalized(request.getUsername().toLowerCase())
                .nickname(request.getNickname())
                .email(request.getEmail())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .build();

        userRepository.save(user);
        return createSession(user);
    }

    @Transactional
    public AuthResult login(LoginRequest request) {
        User user = userRepository.findByUsernameNormalized(request.getUsername().toLowerCase())
                .orElseThrow(() -> new BusinessException("账号或密码错误", HttpStatus.UNAUTHORIZED));

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException("账号或密码错误", HttpStatus.UNAUTHORIZED);
        }

        return createSession(user);
    }

    @Transactional
    public void resetPassword(String username, String email, String newPassword) {
        User user = userRepository.findByUsernameNormalized(username.toLowerCase())
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));

        if (user.getEmail() == null || !user.getEmail().equalsIgnoreCase(email)) {
            throw new BusinessException("邮箱不匹配", HttpStatus.BAD_REQUEST);
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    @Transactional
    public void logout(String sessionToken) {
        if (sessionToken != null) {
            String tokenHash = sessionUtil.hashToken(sessionToken);
            userSessionRepository.findById(tokenHash).ifPresent(userSessionRepository::delete);
        }
    }

    public UserResponse getCurrentUser(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));

        return toUserResponse(user);
    }

    @Transactional
    public UserResponse updateNickname(String userId, String nickname) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));
        user.setNickname(nickname);
        userRepository.save(user);
        return toUserResponse(user);
    }

    @Transactional
    public void updatePassword(String userId, String oldPassword, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在"));

        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new BusinessException("原密码错误", HttpStatus.BAD_REQUEST);
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    private UserResponse toUserResponse(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .build();
    }

    private AuthResult createSession(User user) {
        String sessionToken = sessionUtil.generateSessionToken();
        String tokenHash = sessionUtil.hashToken(sessionToken);
        LocalDateTime expiresAt = sessionUtil.calculateExpiryDate();

        UserSession session = UserSession.builder()
                .tokenHash(tokenHash)
                .userId(user.getId())
                .expiresAt(expiresAt)
                .build();

        userSessionRepository.save(session);

        UserResponse userResponse = UserResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .build();

        return new AuthResult(sessionToken, expiresAt, userResponse);
    }

    public static class AuthResult {
        private final String sessionToken;
        private final LocalDateTime expiresAt;
        private final UserResponse userResponse;

        public AuthResult(String sessionToken, LocalDateTime expiresAt, UserResponse userResponse) {
            this.sessionToken = sessionToken;
            this.expiresAt = expiresAt;
            this.userResponse = userResponse;
        }

        public String getSessionToken() { return sessionToken; }
        public LocalDateTime getExpiresAt() { return expiresAt; }
        public UserResponse getUserResponse() { return userResponse; }
    }
}
