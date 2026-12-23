package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.AdminPhoneCheckDTO;
import com.wegotcha.backend.dto.ConfirmPhoneRequest;
import com.wegotcha.backend.dto.PhoneCheckDTO;
import com.wegotcha.backend.dto.SavePhoneRequest;
import com.wegotcha.backend.service.AdminAuditService;
import com.wegotcha.backend.service.PhoneCheckService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PhoneCheckController {
    private final PhoneCheckService service;
    private final AdminAuditService audit;

    @GetMapping("/phone-check")
    public PhoneCheckDTO mine() {
        return service.mine();
    }

    /** Adds or corrects the number, until it is verified. */
    @PutMapping("/phone-check")
    public PhoneCheckDTO save(@Valid @RequestBody SavePhoneRequest req) {
        return service.save(req.phone());
    }

    @PostMapping("/phone-check")
    public PhoneCheckDTO request() {
        return service.request();
    }

    @PostMapping("/phone-check/confirm")
    public PhoneCheckDTO confirm(@Valid @RequestBody ConfirmPhoneRequest req) {
        return service.confirm(req.code());
    }

    @GetMapping("/admin/phone-checks")
    @PreAuthorize("hasRole('ADMIN')")
    public List<AdminPhoneCheckDTO> open() {
        return service.open();
    }

    @PostMapping("/admin/phone-checks/{id}/sent")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminPhoneCheckDTO markSent(@PathVariable Long id) {
        AdminPhoneCheckDTO d = service.markSent(id);
        audit.record("SEND_PHONE_CODE", "USER", d.userId(), "phone check " + id);
        return d;
    }
}
