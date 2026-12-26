package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.PromoCode;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.PromoCodeRepository;
import com.wegotcha.backend.service.InviteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class InviteController {
    private final InviteService service;
    private final PromoCodeRepository promos;
    private final CurrentUser currentUser;

    @GetMapping("/invites")
    public InviteDTO mine() {
        return service.mine(currentUser.requireNonAdmin());
    }

    @PostMapping("/invites/code")
    public Map<String, String> enter(@Valid @RequestBody CodeRequest request) {
        return Map.of("message", service.enter(currentUser.requireNonAdmin(), request.code()));
    }

    @GetMapping("/admin/promo-codes")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<PromoCode> list(@RequestParam(defaultValue = "0") int page) {
        return promos.findAllByOrderByIdDesc(PageRequest.of(Math.max(0, page), 20));
    }

    @PostMapping("/admin/promo-codes")
    @PreAuthorize("hasRole('ADMIN')")
    public PromoCode create(@Valid @RequestBody PromoCodeRequest request) {
        return service.create(request);
    }

    @PutMapping("/admin/promo-codes/{id}/active")
    @PreAuthorize("hasRole('ADMIN')")
    public PromoCode setActive(@PathVariable Long id, @RequestParam boolean active) {
        return service.setActive(id, active);
    }
}
