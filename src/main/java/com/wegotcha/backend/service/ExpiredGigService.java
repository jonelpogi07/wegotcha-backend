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

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * Closes open gigs whose scheduled time has passed, and gigs without a date whose poster no longer answers "still need help?".
 * Refunds the posting cost when nobody applied, and tells everyone on the gig.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ExpiredGigService {
    private static final LocalTime MORNING = LocalTime.of(7, 0), EVENING = LocalTime.of(18, 0), NIGHT = LocalTime.of(21, 0);
    /** A "Today" gig posted after this is asked the next day, not three hours later. */
    private static final LocalTime LATE_POST = LocalTime.of(15, 0);
    private static final int FLEXIBLE_DAYS = 14;
    private static final Duration ANSWER_TIME = Duration.ofHours(24);
    private static final Duration FIRST_WAIT = Duration.ofHours(2), LONG_WAIT = Duration.ofHours(24);

    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final GigCoinLedgerService gigCoinLedgerService;
    private final SystemSettingsService systemSettingsService;
    private final ChatNotificationService chatNotificationService;

    @Scheduled(fixedRate = 1_800_000)
    @Transactional
    public void closePastDueGigs() {
        List<JobPost> due = jobRepo.findByStatusAndScheduledAtBefore(JobStatus.OPEN, ManilaTime.now());
        for (JobPost j : due) {
            List<Application> applications = close(j);
            chatNotificationService.postGigExpiredNoticeToPoster(j);
            applications.forEach(chatNotificationService::postGigExpiredNotice);
        }
        if (!due.isEmpty()) log.info("Closed {} past-due gig(s)", due.size());
        checkQuietGigs(ManilaTime.now());
        closeUnansweredBookings(ManilaTime.now());
        closeNeverArrived(ManilaTime.now());
    }

    /** A booking is a question to one person. A new price or an accepted invitation is an answer, so the 24 hours start again. */
    private void closeUnansweredBookings(LocalDateTime now) {
        LocalDateTime before = now.minus(ANSWER_TIME);
        for (Long id : jobRepo.findOldOpenBookingIds(before)) {
            JobPost j = jobRepo.findByIdForUpdate(id).filter(b -> b.getStatus() == JobStatus.OPEN).orElse(null);
            if (j == null || applicationRepo.findByJobId(id).stream().anyMatch(a -> lastMove(a).isAfter(before))) continue;
            chatNotificationService.postBookingUnanswered(j, close(j));
        }
    }

    private static LocalDateTime lastMove(Application a) {
        LocalDateTime last = a.getStatusChangedAt() == null || a.getStatusChangedAt().isBefore(a.getCreatedAt()) ? a.getCreatedAt() : a.getStatusChangedAt();
        List<OfferEntry> offers = a.getOfferHistory();
        if (offers == null || offers.isEmpty()) return last;
        LocalDateTime offer = LocalDateTime.parse(offers.get(offers.size() - 1).getCreatedAt());
        return offer.isAfter(last) ? offer : last;
    }

    /** Nobody used the arrival code: the gig ends, so the fee kept for it is free again. Either side can still report the other. */
    private void closeNeverArrived(LocalDateTime now) {
        for (Long id : jobRepo.findNeverArrivedIds(now.minusDays(GigAutoCompleteService.DAYS), now.minusDays(FLEXIBLE_DAYS))) {
            JobPost j = jobRepo.findByIdForUpdate(id).filter(g -> g.getStatus() == JobStatus.IN_PROGRESS && g.getArrivedAt() == null).orElse(null);
            if (j == null) continue;
            j.setStatus(JobStatus.CANCELLED);
            j.setUpdatedAt(now);
            jobRepo.save(j);
            applicationRepo.findById(j.getAcceptedApplicationId()).ifPresent(chatNotificationService::postNeverArrivedNotice);
        }
    }

    /** Asks, reminds and closes only in the daytime. Ids first, so each gig is read fresh under its lock and a "yes" is never missed. */
    void checkQuietGigs(LocalDateTime now) {
        if (now.toLocalTime().isBefore(MORNING) || !now.toLocalTime().isBefore(NIGHT)) return;
        jobRepo.clearAnsweredAsks(now);
        for (Long id : jobRepo.findQuietOpenGigIds(now.minus(FIRST_WAIT))) {
            jobRepo.findByIdForUpdate(id).filter(j -> j.getStatus() == JobStatus.OPEN).ifPresent(j -> checkQuietGig(j, now));
        }
    }

    private void checkQuietGig(JobPost j, LocalDateTime now) {
        if (j.getStillOpenAskedAt() != null) {
            if (!now.isBefore(j.getStillOpenAskedAt().plus(ANSWER_TIME))) {
                chatNotificationService.postGigUnansweredClosed(j, close(j));
            }
            return;
        }
        boolean nobody = j.getNoApplicantsAt() == null && !now.isBefore(noApplicantsDue(j))
            && applicationRepo.countByJobIdAndStatusNotIn(j.getId(), List.of(ApplicationStatus.INVITED)) == 0;
        if (nobody) j.setNoApplicantsAt(now); // the gig page shows the choices from here on
        if (j.getScheduledAt() == null && !now.isBefore(askDue(j))) {
            j.setStillOpenAskedAt(now);
            chatNotificationService.postStillNeeded(j);
        } else if (nobody) {
            chatNotificationService.postNoApplicants(j);
        }
    }

    private static LocalDateTime noApplicantsDue(JobPost j) {
        boolean soon = j.getTiming() == JobTiming.URGENT
            || (j.getScheduledAt() != null && j.getScheduledAt().isBefore(j.getCreatedAt().plusDays(2)));
        return j.getCreatedAt().plus(soon ? FIRST_WAIT : LONG_WAIT);
    }

    /** "Today" gigs: that evening, or the next morning when posted late. After a late "yes": the next evening. Others: two weeks. */
    private static LocalDateTime askDue(JobPost j) {
        LocalDateTime from = j.getStillOpenAt() != null ? j.getStillOpenAt() : j.getCreatedAt();
        if (j.getTiming() != JobTiming.URGENT) return from.plusDays(FLEXIBLE_DAYS);
        if (!from.toLocalTime().isAfter(LATE_POST)) return from.toLocalDate().atTime(EVENING);
        return from.toLocalDate().plusDays(1).atTime(j.getStillOpenAt() != null ? EVENING : MORNING);
    }

    private List<Application> close(JobPost j) {
        List<Application> applications = applicationRepo.findByJobId(j.getId());
        // Same rule as a poster cancelling: no applicants, or a service booking nobody accepted, means the cost comes back.
        boolean directService = j.getSourceType() == GigSourceType.SERVICE && j.getTargetProviderId() != null;
        if (applications.isEmpty() || directService) {
            int refund = ServiceFee.postCost(j, systemSettingsService);
            if (refund > 0) {
                gigCoinLedgerService.creditUser(j.getPoster(), refund, TransactionType.GIG_CANCEL_REFUND,
                    "Gig expired refund for gig #" + j.getId(), j, "system");
            }
        }
        j.setStatus(JobStatus.CANCELLED);
        j.setUpdatedAt(ManilaTime.now());
        jobRepo.save(j);
        return applications;
    }
}
