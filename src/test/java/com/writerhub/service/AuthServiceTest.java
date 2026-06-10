
package com.writerhub.service;

import com.writerhub.dto.request.LoginRequest;
import com.writerhub.dto.request.RegisterRequest;
import com.writerhub.dto.response.UserResponse;
import com.writerhub.entity.User;
import com.writerhub.entity.UserSession;
import com.writerhub.exception.BusinessException;
import com.writerhub.repository.UserRepository;
import com.writerhub.repository.UserSessionRepository;
import com.writerhub.util.SessionUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserSessionRepository userSessionRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private SessionUtil sessionUtil;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, userSessionRepository, passwordEncoder, sessionUtil);
    }

    @Test
    void register_NewUser_Success() {
        RegisterRequest request = RegisterRequest.builder()
                .username("testuser")
                .nickname("Test User")
                .password("password123")
                .build();

        when(userRepository.existsByUsernameNormalized("testuser")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("encodedPassword");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sessionUtil.generateSessionToken()).thenReturn("sessionToken123");
        when(sessionUtil.hashToken("sessionToken123")).thenReturn("hashedToken");
        when(sessionUtil.calculateExpiryDate()).thenReturn(LocalDateTime.now().plusDays(7));

        AuthService.AuthResult result = authService.register(request);

        assertNotNull(result);
        assertNotNull(result.getSessionToken());
        assertNotNull(result.getUserResponse());
        assertEquals("testuser", result.getUserResponse().getUsername());
        verify(userRepository).save(any(User.class));
        verify(userSessionRepository).save(any(UserSession.class));
    }

    @Test
    void register_ExistingUsername_Throws409() {
        RegisterRequest request = RegisterRequest.builder()
                .username("testuser")
                .nickname("Test User")
                .password("password123")
                .build();

        when(userRepository.existsByUsernameNormalized("testuser")).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.register(request));
        assertEquals(HttpStatus.CONFLICT, ex.getHttpStatus());
        assertEquals("用户名已存在", ex.getMessage());
    }

    @Test
    void login_CorrectCredentials_Success() {
        LoginRequest request = LoginRequest.builder()
                .username("testuser")
                .password("password123")
                .build();

        User user = User.builder()
                .id("user123")
                .username("testuser")
                .usernameNormalized("testuser")
                .nickname("Test User")
                .passwordHash("encodedPassword")
                .build();

        when(userRepository.findByUsernameNormalized("testuser")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("password123", "encodedPassword")).thenReturn(true);
        when(sessionUtil.generateSessionToken()).thenReturn("sessionToken123");
        when(sessionUtil.hashToken("sessionToken123")).thenReturn("hashedToken");
        when(sessionUtil.calculateExpiryDate()).thenReturn(LocalDateTime.now().plusDays(7));

        AuthService.AuthResult result = authService.login(request);

        assertNotNull(result);
        assertEquals("sessionToken123", result.getSessionToken());
        assertEquals("testuser", result.getUserResponse().getUsername());
    }

    @Test
    void login_IncorrectPassword_Throws401() {
        LoginRequest request = LoginRequest.builder()
                .username("testuser")
                .password("wrongpassword")
                .build();

        User user = User.builder()
                .id("user123")
                .username("testuser")
                .usernameNormalized("testuser")
                .passwordHash("encodedPassword")
                .build();

        when(userRepository.findByUsernameNormalized("testuser")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrongpassword", "encodedPassword")).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.login(request));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getHttpStatus());
        assertEquals("账号或密码错误", ex.getMessage());
    }

    @Test
    void getCurrentUser_Exists_Success() {
        User user = User.builder()
                .id("user123")
                .username("testuser")
                .nickname("Test User")
                .email("test@example.com")
                .build();

        when(userRepository.findById("user123")).thenReturn(Optional.of(user));

        UserResponse response = authService.getCurrentUser("user123");

        assertNotNull(response);
        assertEquals("user123", response.getId());
        assertEquals("testuser", response.getUsername());
    }
}
