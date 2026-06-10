package com.writerhub.controller;

import com.writerhub.dto.response.UserResponse;
import com.writerhub.security.UserContext;
import com.writerhub.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/account")
public class AccountController {

    private final AuthService authService;

    public AccountController(AuthService authService) {
        this.authService = authService;
    }

    @PatchMapping("/profile")
    public ResponseEntity<UserResponse> updateProfile(@RequestBody Map<String, String> body) {
        String nickname = body.get("nickname");
        String userId = UserContext.getUserId();
        UserResponse response = authService.updateNickname(userId, nickname);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/password")
    public ResponseEntity<Map<String, Boolean>> updatePassword(@RequestBody Map<String, String> body) {
        String oldPassword = body.get("old_password");
        String newPassword = body.get("new_password");
        String userId = UserContext.getUserId();
        authService.updatePassword(userId, oldPassword, newPassword);
        return ResponseEntity.ok(Map.of("ok", true));
    }
}
