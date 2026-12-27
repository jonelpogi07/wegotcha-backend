package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.IdCheckStatus;
import com.wegotcha.backend.domain.IdType;
import com.wegotcha.backend.dto.AdminIdCheckDTO;
import com.wegotcha.backend.dto.IdCheckDTO;
import com.wegotcha.backend.dto.RejectIdCheckRequest;
import com.wegotcha.backend.service.AdminAuditService;
import com.wegotcha.backend.service.IdCheckService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class IdCheckController {
    private final IdCheckService service;
    private final AdminAuditService audit;

    @GetMapping("/id-check")
    public IdCheckDTO mine() {
        return service.mine();
    }

    @PostMapping("/id-check")
    public IdCheckDTO submit(@RequestParam IdType idType, @RequestParam String idNumber,
                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate birthDate,
                             @RequestParam(defaultValue = "false") boolean consent,
                             @RequestParam MultipartFile idPhoto, @RequestParam MultipartFile selfie) {
        return service.submit(idType, idNumber, birthDate, consent, idPhoto, selfie);
    }

    @GetMapping("/admin/id-checks")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminIdCheckDTO> list(@RequestParam(defaultValue = "PENDING") IdCheckStatus status,
                                      @RequestParam(defaultValue = "0") int page) {
        return service.list(status, page);
    }

    @GetMapping("/admin/id-checks/{id}/{photo:id|selfie}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<byte[]> photo(@PathVariable Long id, @PathVariable String photo) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore())
                .body(service.photo(id, "selfie".equals(photo)));
    }

    @PostMapping("/admin/id-checks/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminIdCheckDTO approve(@PathVariable Long id) {
        AdminIdCheckDTO d = service.approve(id);
        service.sweepSoon();
        audit.record("APPROVE_ID", "USER", d.userId(), "id check " + id);
        return d;
    }

    @PostMapping("/admin/id-checks/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminIdCheckDTO reject(@PathVariable Long id, @Valid @RequestBody RejectIdCheckRequest req) {
        AdminIdCheckDTO d = service.reject(id, req.reason());
        service.sweepSoon();
        audit.record("REJECT_ID", "USER", d.userId(), "id check " + id + ": " + d.reason());
        return d;
    }
}
