package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.AuthResponse;
import com.wegotcha.backend.dto.DeviceLoginDTO;
import com.wegotcha.backend.dto.DeviceLoginRequest;
import com.wegotcha.backend.mapper.UserMapper;
import com.wegotcha.backend.security.JwtService;
import com.wegotcha.backend.service.DeviceLoginService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DeviceLoginController {
    private final DeviceLoginService service;
    private final CurrentUser currentUser;
    private final JwtService jwtService;

    /** Public: the key itself is the proof. Rate limited like the other /auth calls. */
    @PostMapping("/auth/device-login")
    public AuthResponse login(@Valid @RequestBody DeviceLoginRequest req) {
        User u = service.login(req.key());
        return AuthResponse.builder().accessToken(jwtService.issue(u)).tokenType("Bearer")
            .expiresIn(jwtService.getExpiryMs(u)).user(UserMapper.toDto(u)).build();
    }

    @PostMapping("/users/me/device-logins")
    public DeviceLoginDTO enable() {
        return service.enable(currentUser.get());
    }

    @DeleteMapping("/users/me/device-logins/{id}")
    public void disable(@PathVariable Long id) {
        service.disable(currentUser.get(), id);
    }
}
