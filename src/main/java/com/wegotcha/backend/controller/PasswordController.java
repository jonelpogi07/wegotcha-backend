package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.AuthResponse;
import com.wegotcha.backend.dto.ChangePasswordRequest;
import com.wegotcha.backend.mapper.UserMapper;
import com.wegotcha.backend.security.JwtService;
import com.wegotcha.backend.service.PasswordService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PasswordController {
    private final PasswordService passwords;
    private final CurrentUser currentUser;
    private final JwtService jwtService;

    @PostMapping("/admin/users/{id}/reset-password")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, String> reset(@PathVariable Long id) {
        return Map.of("temporaryPassword", passwords.resetByAdmin(id));
    }

    /** Returns a fresh token, because changing the password ends every existing session, this one included. */
    @PostMapping("/users/me/password")
    public AuthResponse change(@Valid @RequestBody ChangePasswordRequest req) {
        User u = passwords.change(currentUser.get(), req.currentPassword(), req.newPassword());
        return AuthResponse.builder().accessToken(jwtService.issue(u)).tokenType("Bearer")
            .expiresIn(jwtService.getExpiryMs(u)).user(UserMapper.toDto(u)).build();
    }
}
