package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AppealController {
    private static final Logger log = LoggerFactory.getLogger(AppealController.class);
    private final ReportRepository reportRepo;
    private final AppealRepository appealRepo;
    private final CurrentUser currentUser;
    private final com.wegotcha.backend.service.ChatNotificationService chatNotificationService;

    private static final int MAX_EVIDENCE_FILES = 5;
    private static final long MAX_EVIDENCE_SIZE = 8L * 1024 * 1024;

    @Transactional
    @PostMapping("/reports/{reportId}/appeal")
    public AppealDTO appeal(@PathVariable Long reportId, @jakarta.validation.Valid @RequestBody CreateAppealRequest req) {
        List<AppealEvidenceDTO> evidenceInput = req.getEvidence();
        if (evidenceInput != null) {
            if (evidenceInput.size() > MAX_EVIDENCE_FILES) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Too many evidence files (max " + MAX_EVIDENCE_FILES + ")");
            }
            for (AppealEvidenceDTO dto : evidenceInput) {
                if (dto.getSize() != null && dto.getSize() > MAX_EVIDENCE_SIZE) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Evidence file too large (max 8 MB)");
                }
                UploadUrl.requireUploadUrl(dto.getUrl(), false);
                if (dto.getUrl() != null && dto.getUrl().startsWith("data:image/")) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Base64 evidence data URLs are not allowed. Upload evidence via POST /api/v1/uploads/appeal and submit the returned Cloudinary URL instead.");
                }
            }
        }
        Report r = reportRepo.findById(reportId).orElseThrow();
        User u = currentUser.requireNonAdmin();
        if (r.getType() != ReportType.GIG_REPORT) {
            // Chat, user and listing reports are decided by admins and have no appeal window.
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Only gig reports can be appealed");
        }
        if (r.getTargetUser() == null || !r.getTargetUser().getId().equals(u.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the reported party can appeal this report");
        }
        if (r.getStatus() != ReportStatus.PENDING) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "This report is no longer open for appeals");
        }
        if (appealRepo.findByReportId(reportId).isPresent()) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "An appeal has already been filed for this report");
        }
        if (r.getAppealDeadline() != null && r.getAppealDeadline().isBefore(ManilaTime.now())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Appeal deadline has passed");
        }
        r.setStatus(ReportStatus.APPEALED);
        r.setAppealedAt(ManilaTime.now());
        reportRepo.save(r);
        List<AppealEvidence> evidence = req.getEvidence() != null ? req.getEvidence().stream().map(dto -> {
            AppealEvidence e = new AppealEvidence();
            e.setId(dto.getId());
            e.setName(dto.getName());
            e.setType(dto.getType());
            e.setSize(dto.getSize());
            e.setUrl(dto.getUrl());
            return e;
        }).collect(Collectors.toList()) : null;
        
        Appeal a = Appeal.builder()
            .report(r)
            .appellant(u)
            .reason(req.getReason())
            .evidence(evidence)
            .build();
        log.info("Creating appeal for reportId={} with {} evidence file(s)", reportId, evidence != null ? evidence.size() : 0);
        appealRepo.save(a);
        chatNotificationService.postAppealNotice(a, r);
        return toDto(a);
    }

    private AppealDTO toDto(Appeal a) {
        AppealDTO d = new AppealDTO();
        d.setId(a.getId());
        d.setReportId(a.getReport().getId());
        d.setAppellantId(a.getAppellant().getId());
        d.setReason(a.getReason());
        d.setStatus(a.getStatus());
        d.setCreatedAt(a.getCreatedAt());
        d.setReviewedAt(a.getReviewedAt());
        if (a.getEvidence() != null) {
            d.setEvidence(a.getEvidence().stream().map(e -> {
                AppealEvidenceDTO dto = new AppealEvidenceDTO();
                dto.setId(e.getId());
                dto.setName(e.getName());
                dto.setType(e.getType());
                dto.setSize(e.getSize());
                dto.setUrl(e.getUrl());
                return dto;
            }).collect(Collectors.toList()));
        }
        return d;
    }
}