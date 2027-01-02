package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Hired work where the arrival code was never used. Both people are asked twice, a day apart, if it happened.
 * A yes stands unless the other says no within 24 hours (GigAutoCompleteService completes it). No yes at all closes the gig without a fee.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GigHappenedService {
    static final int ASKS = 2, FIRST_ASK_DAYS = 1, FIRST_ASK_DAYS_ANY_DAY = 12;
    static final int UNUSED_ALERT = 3, UNUSED_DAYS = 30;
    private static final LocalTime MORNING = LocalTime.of(7, 0), NIGHT = LocalTime.of(21, 0);

    private final JobPostRepository jobs;
    private final ApplicationRepository applications;
    private final JobCompletionService completion;
    private final ChatNotificationService notices;
    private final ApplicationEventPublisher publisher;
    private final PlatformTransactionManager txManager;

    @Scheduled(fixedRate = 1_800_000)
    public void run() { sweep(ManilaTime.now()); }

    void sweep(LocalDateTime now) {
        if (now.toLocalTime().isBefore(MORNING) || !now.toLocalTime().isBefore(NIGHT)) return;
        for (Long id : jobs.findNeverArrivedIds(now.minusDays(FIRST_ASK_DAYS), now.minusDays(FIRST_ASK_DAYS_ANY_DAY))) {
            try {
                new TransactionTemplate(txManager).executeWithoutResult(tx -> step(id, now));
            } catch (RuntimeException e) {
                log.error("Asking about gig #{} failed; continuing with the rest", id, e);
            }
        }
    }

    private void step(Long id, LocalDateTime now) {
        JobPost j = jobs.findByIdForUpdate(id).orElseThrow();
        if (!waiting(j) || j.waitsForAnswer()) return;
        if (j.getHappenedAskedAt() != null && j.getHappenedAskedAt().isAfter(now.minusDays(1))) return;
        Application hired = applications.findById(j.getAcceptedApplicationId()).orElseThrow();
        if (j.getHappenedAsks() >= ASKS) {
            closeUnused(j, hired, now);
            return;
        }
        j.setHappenedAsks(j.getHappenedAsks() + 1);
        j.setHappenedAskedAt(now);
        jobs.save(j);
        notices.postDidItHappen(hired);
    }

    private static boolean waiting(JobPost j) { return j.getStatus() == JobStatus.IN_PROGRESS && j.getArrivedAt() == null; }

    private void closeUnused(JobPost j, Application hired, LocalDateTime now) {
        j.setStatus(JobStatus.CANCELLED);
        j.setUpdatedAt(now);
        codeUnused(j, hired, now);
        notices.postNeverArrivedNotice(hired);
    }

    /** A gig that ended after its start with the code unused counts for both people, whoever ended it. The caller holds the gig lock. */
    @Transactional
    public void codeUnused(JobPost j, Application hired, LocalDateTime now) {
        j.setCodeUnusedAt(now);
        jobs.saveAndFlush(j);
        Long workerId = hired.getApplicant().getId(), clientId = j.getPoster().getId();
        LocalDateTime since = now.minusDays(UNUSED_DAYS);
        alertUnused(workerId, jobs.countCodeUnused(workerId, since), j);
        alertUnused(clientId, jobs.countCodeUnusedByPoster(clientId, since), j);
    }

    private void alertUnused(Long userId, long unused, JobPost j) {
        if (unused < UNUSED_ALERT) return;
        publisher.publishEvent(new AdminAlerts.Alert(userId, "Gigs without a used code",
            "had " + unused + " gigs in 30 days that ended after the start without the arrival code being used.",
            "/admin?tab=users", "code-unused:" + userId + ":" + j.getId()));
    }

    /** The caller holds the gig lock and has checked that this person is the client or the worker. Hours are for hourly gigs. */
    @Transactional
    public void answer(JobPost j, boolean client, boolean happened, Double hours, User by) {
        if (!waiting(j) || j.getHappenedAsks() == 0) throw conflict("There is nothing to answer for this gig");
        if (j.getFlaggedAt() != null || jobs.hasOpenReport(j.getId())) throw conflict("Admin is checking this gig. Please wait.");
        Boolean before = client ? j.getClientSaysHappened() : j.getWorkerSaysHappened();
        if (Boolean.TRUE.equals(before)) {
            if (happened) return;
            throw conflict("You already said this gig happened");
        }
        boolean hoursDiffer = false;
        if (happened && j.getCompensationType() == CompensationType.HOURLY) {
            if (hours != null || j.hoursMissing()) requireHours(hours);
            // The worker pays the fee for these hours, so the client may lower them. A worker who disagrees with the client's hours needs an admin.
            if (j.hoursMissing() || (client && hours != null && hours < j.getHoursWorked())) j.setHoursWorked(hours);
            else hoursDiffer = !client && hours != null && !hours.equals(j.getHoursWorked());
        }
        if (client) j.setClientSaysHappened(happened);
        else j.setWorkerSaysHappened(happened);
        Boolean other = client ? j.getWorkerSaysHappened() : j.getClientSaysHappened();
        Application hired = applications.findById(j.getAcceptedApplicationId()).orElseThrow();
        if (happened && j.getSaidHappenedAt() == null) j.setSaidHappenedAt(ManilaTime.now());
        if (other == null) {
            jobs.save(j);
            if (happened) notices.postSaidItHappened(hired, by, client);
        } else if (other != happened) {
            j.flag(JobPost.HAPPENED_DISPUTE);
            jobs.save(j);
            notices.postHappenedDispute(hired);
        } else if (hoursDiffer) {
            hoursCheck(j, hired);
        } else if (happened) {
            complete(j);
            notices.postGigCompletedNotice(hired, by);
        } else {
            closeUnused(j, hired, ManilaTime.now());
        }
    }

    public static void requireHours(Double hours) {
        if (hours == null || !(hours >= 0.5 && hours <= 500)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Write how many hours the work took, from 0.5 to 500");
        }
    }

    /**
     * An hourly gig that is about to close by itself needs hours the worker knows about: they pay the fee for them.
     * Returns false when it must stay open: both are asked first, and a day later an admin gets it.
     */
    boolean hoursReady(JobPost j, Application hired, LocalDateTime now) {
        boolean codeUnused = j.getArrivedAt() == null;
        boolean clientAlone = codeUnused && j.getCompensationType() == CompensationType.HOURLY && !Boolean.TRUE.equals(j.getWorkerSaysHappened());
        if (!j.hoursMissing() && !clientAlone) return true;
        if (!codeUnused && j.getHoursAskedAt() == null) {
            j.setHoursAskedAt(now);
            jobs.save(j);
            notices.postWriteHours(hired);
        } else if (codeUnused || !j.getHoursAskedAt().isAfter(now.minusDays(1))) {
            hoursCheck(j, hired);
        }
        return false;
    }

    private void hoursCheck(JobPost j, Application hired) {
        j.flag(JobPost.HOURS_CHECK);
        jobs.save(j);
        notices.postHoursCheck(hired);
    }

    /** Both agree, nobody objected, or an admin decided: same ending as a gig whose code was used. */
    void complete(JobPost j) {
        if (j.getArrivedAt() == null) j.setArrivedAt(j.getSaidHappenedAt() == null ? ManilaTime.now() : j.getSaidHappenedAt());
        completion.complete(j, null);
    }

    /** An admin answers a marked gig. Cancelling is the usual admin cancel. An hourly gig needs its hours to close. */
    @Transactional
    public void settle(JobPost j, boolean completed, Double hours) {
        if (j.getStatus() != JobStatus.IN_PROGRESS || j.getFlaggedAt() == null) throw conflict("This gig is not waiting for you");
        Application hired = applications.findById(j.getAcceptedApplicationId()).orElseThrow();
        if (completed) {
            if (j.getCompensationType() == CompensationType.HOURLY && hours != null) {
                requireHours(hours);
                j.setHoursWorked(hours);
            }
            complete(j);
            notices.postAdminSettledGig(hired, "Admin checked \"" + j.getTitle() + "\" and closed it as completed.");
            return;
        }
        j.setFlaggedAt(null);
        j.setNotFinishedCount(0);
        j.setWorkerDoneAt(null);
        j.setHoursWorked(null);
        j.setHoursAskedAt(null);
        if (j.getArrivedAt() != null) {
            j.setNotFinishedAt(ManilaTime.now()); // the days until it closes by itself start again
        } else {
            j.setHappenedAsks(0);
            j.setHappenedAskedAt(null);
            j.setWorkerSaysHappened(null);
            j.setClientSaysHappened(null);
            j.setSaidHappenedAt(null);
        }
        jobs.save(j);
        notices.postAdminSettledGig(hired, "Admin checked \"" + j.getTitle() + "\". You can continue the gig.");
    }

    private static ResponseStatusException conflict(String m) { return new ResponseStatusException(HttpStatus.CONFLICT, m); }
}
