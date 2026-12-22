package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class GigCoinRefundService {
    private final ReportRepository reportRepo;
    private final AppealRepository appealRepo;
    private final UserRepository userRepo;
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final GigCoinLedgerService gigCoinLedgerService;
    private final NotificationService notifications;
    private final SystemSettingsService systemSettings;

    @Scheduled(fixedRate = 3600000) // Run every hour
    @Transactional
    public void evaluateGigCoinRefunds() {
        log.info("Evaluating GigCoin refunds for expired appeals...");
        LocalDateTime now = ManilaTime.now();
        
        // Find reports where appeal deadline has passed and no appeal was filed, or appeal was rejected
        List<Report> pendingReports = reportRepo.findDueForRefund(ReportStatus.PENDING, now);
        
        for (Report report : pendingReports) {
            refund(report);
        }
        
        // Also check appealed reports where appeal was rejected
        List<Report> appealedReports = reportRepo.findDueForRefund(ReportStatus.APPEALED, now);
        
        for (Report report : appealedReports) {
            // Check if appeal was rejected
            Appeal appeal = appealRepo.findByReportId(report.getId()).orElse(null);
            if (appeal != null && appeal.getStatus() == AppealStatus.REJECTED) {
                refund(report);
            }
        }
    }
    
    /** Single payout path for both the admin decision and the hourly evaluator. Idempotent per report. */
    @Transactional
    public void refund(Report candidate) {
        Report report = reportRepo.findByIdForUpdate(candidate.getId()).orElse(null);
        if (report == null) return;
        if (Boolean.TRUE.equals(report.getRefunded())) {
            return; // Already refunded
        }
        
        // Determine who gets the refund based on who reported
        // If client reported gigster no-show, refund goes to client
        // If gigster reported client no-show, refund goes to gigster
        User reporter = report.getReporter();
        int refundAmount = resolveRefundAmount(report, reporter);
        if (reporter != null && refundAmount > 0) {
            User lockedReporter = userRepo.findByIdForUpdate(reporter.getId()).orElseThrow();
            gigCoinLedgerService.creditUser(lockedReporter, refundAmount, TransactionType.REPORT_REFUND,
                "No-show report refund #" + report.getId(), report.getJob(), "system");
            log.info("Refunded {} GigCoin(s) to user {} for report {}", refundAmount, lockedReporter.getId(), report.getId());
            JobPost job = report.getJob();
            // Replaces the old 'system' row in the report thread, which chat now hides.
            notifications.notify(lockedReporter, null, NotificationType.WALLET, "GigCoins refunded",
                refundAmount + " GigCoin" + (refundAmount == 1 ? " was" : "s were") + " refunded to your wallet"
                    + (job != null && job.getTitle() != null ? " for \"" + job.getTitle() + "\"" : "") + ".",
                job != null ? "/jobs/" + job.getId() : null, "gigcoin-refund:" + report.getId());
        }
        
        report.setRefunded(true);
        report.setRefundedAt(ManilaTime.now());
        report.setStatus(ReportStatus.REFUNDED);
        reportRepo.save(report);
        
        // Update job/application gigCoinRefunded flag
        if (report.getJob() != null) {
            JobPost job = report.getJob();
            job.setGigCoinRefunded(true);
            job.setRefundedAt(ManilaTime.now());
            jobRepo.save(job);
        }
    }

    /** What the client paid to post this gig or booking, and so what they get back when it is refunded. */
    public static int postCost(JobPost j, SystemSettingsService settings) {
        if (j.getGigPostCost() != null) return j.getGigPostCost();
        return j.getSourceType() == GigSourceType.SERVICE ? settings.getStandardGigPostCost() : 0;
    }

    private int resolveRefundAmount(Report report, User reporter) {
        JobPost job = report.getJob();
        if (job != null && reporter != null && job.getPoster() != null
                && job.getSourceType() == GigSourceType.SERVICE && reporter.getId().equals(job.getPoster().getId())) {
            // A provider who backs out leaves a CANCELLED application; otherwise the client cancelled it themselves.
            boolean clientCancelled = job.getStatus() == JobStatus.CANCELLED
                && (report.getApplication() == null || report.getApplication().getStatus() != ApplicationStatus.CANCELLED);
            return clientCancelled ? 0 : postCost(job, systemSettings);
        }
        if (job != null && reporter != null && job.getPoster() != null
                && reporter.getId().equals(job.getPoster().getId())
                && job.getSourceType() != GigSourceType.SERVICE
                && job.getScreeningFeePaid() != null) {
            return Math.max(0, job.getScreeningFeePaid());
        }
        return 1;
    }
}