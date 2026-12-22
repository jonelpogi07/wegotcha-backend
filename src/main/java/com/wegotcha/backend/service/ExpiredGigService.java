package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Closes open gigs whose scheduled time has passed, refunds the posting cost when nobody applied, and notifies the thread. */
@Service
@RequiredArgsConstructor
@Slf4j
public class ExpiredGigService {
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final GigCoinLedgerService gigCoinLedgerService;
    private final SystemSettingsService systemSettingsService;
    private final ChatNotificationService chatNotificationService;

    @Scheduled(fixedDelay = 300000)
    @Transactional
    public void closePastDueGigs() {
        List<JobPost> due = jobRepo.findByStatusAndScheduledAtBefore(JobStatus.OPEN, ManilaTime.now());
        for (JobPost j : due) close(j);
        if (!due.isEmpty()) log.info("Closed {} past-due gig(s)", due.size());
    }

    void close(JobPost j) {
        List<Application> applications = applicationRepo.findByJobId(j.getId());
        // Same rule as a poster cancelling: no applicants, or a service booking nobody accepted, means the cost comes back.
        boolean directService = j.getSourceType() == GigSourceType.SERVICE && j.getTargetProviderId() != null;
        if (applications.isEmpty() || directService) {
            int refund = j.getGigPostCost() != null
                ? j.getGigPostCost()
                : j.getSourceType() == GigSourceType.SERVICE ? systemSettingsService.getStandardGigPostCost() : 0;
            if (refund > 0) {
                gigCoinLedgerService.creditUser(j.getPoster(), refund, TransactionType.GIG_CANCEL_REFUND,
                    "Gig expired refund for gig #" + j.getId(), j, "system");
            }
        }
        j.setStatus(JobStatus.CANCELLED);
        j.setUpdatedAt(ManilaTime.now());
        jobRepo.save(j);
        chatNotificationService.postGigExpiredNoticeToPoster(j);
        applications.forEach(chatNotificationService::postGigExpiredNotice);
    }
}
