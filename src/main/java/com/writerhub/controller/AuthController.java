
package com.writerhub.controller;

import com.writerhub.dto.request.ForgotPasswordRequest;
import com.writerhub.dto.request.LoginRequest;
import com.writerhub.dto.request.RegisterRequest;
import com.writerhub.dto.response.UserResponse;
import com.writerhub.security.UserContext;
import com.writerhub.service.AuthService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private static final String SESSION_COOKIE_NAME = "writerhub_session";
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request, HttpServletResponse response) {
        AuthService.AuthResult result = authService.register(request);
        setSessionCookie(response, result.getSessionToken(), result.getExpiresAt());
        return ResponseEntity.ok(result.getUserResponse());
    }

    @PostMapping("/login")
    public ResponseEntity<UserResponse> login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        AuthService.AuthResult result = authService.login(request);
        setSessionCookie(response, result.getSessionToken(), result.getExpiresAt());
        return ResponseEntity.ok(result.getUserResponse());
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Boolean>> logout(@CookieValue(name = SESSION_COOKIE_NAME, required = false) String sessionToken,
                                                        HttpServletResponse response) {
        authService.logout(sessionToken);
        clearSessionCookie(response);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Boolean>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        authService.resetPassword(request.getUsername(), request.getEmail(), request.getNewPassword());
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> getCurrentUser() {
        String userId = UserContext.getUserId();
        UserResponse response = authService.getCurrentUser(userId);
        return ResponseEntity.ok(response);
    }

    private void setSessionCookie(HttpServletResponse response, String token, java.time.LocalDateTime expiresAt) {
        long maxAge = java.time.Duration.between(java.time.LocalDateTime.now(), expiresAt).getSeconds();
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE_NAME, token)
                .httpOnly(true)
                .secure(false)
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearSessionCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(false)
                .sameSite("Lax")
                .path("/")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
