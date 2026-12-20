package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
public class ReportController {
    private final ReportRepository reportRepo;
    private final ReportService reportService;
    private final CurrentUser currentUser;

    @GetMapping
    public Page<ReportDTO> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        User u = currentUser.requireNonAdmin();
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(size, 50));
        return reportRepo.findPageForUser(u.getId(), pageable).map(reportService::toDto);
    }

    @GetMapping("/{id}")
    public ReportDTO get(@PathVariable Long id) {
        Report r = reportRepo.findById(id).orElseThrow();
        User u = currentUser.requireNonAdmin();
        if (!r.getReporter().getId().equals(u.getId()) && !r.getTargetUser().getId().equals(u.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Not authorized to view this report");
        }
        return reportService.toDto(r);
    }

    @PostMapping
    public ReportDTO create(@RequestBody CreateReportRequest req) {
        User u = currentUser.requireNonAdmin();
        return reportService.createReport(u, req);
    }

    /** Report a user's profile or a gig, store, service or property listing. */
    @PostMapping("/target")
    public ReportDTO createTarget(@jakarta.validation.Valid @RequestBody CreateTargetReportRequest req) {
        User u = currentUser.requireNonAdmin();
        return reportService.createTargetReport(u, req);
    }
}