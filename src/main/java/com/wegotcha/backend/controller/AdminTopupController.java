package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.AdminTopupRequestDTO;
import com.wegotcha.backend.dto.ReviewTopupRequest;
import com.wegotcha.backend.dto.TopupRequestDTO;
import com.wegotcha.backend.service.GigcoinTopupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/topups")
@RequiredArgsConstructor
public class AdminTopupController {
    private final GigcoinTopupService topupService;
    private final com.wegotcha.backend.service.AdminAuditService audit;

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminTopupRequestDTO> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (size > 100) size = 100;
        return topupService.adminList(status, page, size);
    }

    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public TopupRequestDTO approve(@PathVariable Long id) {
        audit.record("APPROVE_TOPUP", "TOPUP", id, null);
        return topupService.approve(id);
    }

    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    public TopupRequestDTO reject(@PathVariable Long id, @Valid @RequestBody ReviewTopupRequest request) {
        audit.record("REJECT_TOPUP", "TOPUP", id, request.getNote());
        return topupService.reject(id, request.getNote());
    }
}
