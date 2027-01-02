package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/** Closes finished work nobody closed, one transaction per gig, so the worker is not stuck with an open gig. */
@Slf4j
@Service
@RequiredArgsConstructor
public class GigAutoCompleteService {
    static final int DAYS = 3;
    /** The client's time to object after the worker says the work is done. */
    static final int HOURS_TO_OBJECT = 24;

    private final JobPostRepository jobs;
    private final ApplicationRepository applications;
    private final GigHappenedService happened;
    private final ChatNotificationService notices;
    private final PlatformTransactionManager txManager;

    @Scheduled(fixedRate = 3_600_000)
    public void closeDue() {
        LocalDateTime cutoff = ManilaTime.now().minusDays(DAYS), saidDone = ManilaTime.now().minusHours(HOURS_TO_OBJECT);
        for (Long id : jobs.findDueForAutoCompleteIds(cutoff, saidDone)) {
            try {
                new TransactionTemplate(txManager).executeWithoutResult(tx -> close(id, cutoff, saidDone));
            } catch (RuntimeException e) {
                log.error("Auto-complete of gig #{} failed; continuing with the rest", id, e);
            }
        }
    }

    private void close(Long id, LocalDateTime cutoff, LocalDateTime saidDone) {
        JobPost j = jobs.findByIdForUpdate(id).orElseThrow();
        // The client may have said "not finished" since the list was made.
        boolean workerDone = j.getWorkerDoneAt() != null && !j.getWorkerDoneAt().isAfter(saidDone);
        if (!workerDone && j.getNotFinishedAt() != null && j.getNotFinishedAt().isAfter(cutoff)) return;
        if (j.getFlaggedAt() != null) return;
        boolean saidHappened = j.getArrivedAt() == null && j.getSaidHappenedAt() != null;
        if (j.getArrivedAt() == null && !saidHappened) return;
        if (j.getStatus() != com.wegotcha.backend.domain.JobStatus.IN_PROGRESS) return;
        if (jobs.hasOpenNotPaidReport(id)) return;
        Application hired = j.getAcceptedApplicationId() == null ? null : applications.findById(j.getAcceptedApplicationId()).orElse(null);
        if (hired != null && !happened.hoursReady(j, hired, ManilaTime.now())) return;
        happened.complete(j);
        if (hired != null) notices.postGigAutoCompletedNotice(hired, workerDone, saidHappened);
    }
}
