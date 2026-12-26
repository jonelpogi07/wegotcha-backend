package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.CrashReport;
import com.wegotcha.backend.dto.CrashReportRequest;
import com.wegotcha.backend.repository.CrashReportRepository;
import com.wegotcha.backend.service.CrashReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CrashReportController {
    private final CrashReportService service;
    private final CrashReportRepository reports;

    /** Open to everyone: the login screen can break too. */
    @PostMapping("/crash-reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@Valid @RequestBody CrashReportRequest request) {
        service.add(request);
    }

    @GetMapping("/admin/crash-reports")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<CrashReport> list(@RequestParam(defaultValue = "0") int page) {
        return reports.findAllByOrderByLastSeenAtDesc(PageRequest.of(Math.max(0, page), 20));
    }

    /** Fixed: it comes back by itself if it happens again. */
    @DeleteMapping("/admin/crash-reports/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void fixed(@PathVariable Long id) {
        reports.deleteById(id);
    }
}
