package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.ReportRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** What happens when an admin confirms a gig report: 1st is a warning, 2nd pauses, 3rd goes to the admin. */
@Service
@RequiredArgsConstructor
public class StrikeService {
    static final int STRIKE_MONTHS = 6;
    static final int PAUSE_DAYS = 7;

    private final ReportRepository reports;
    private final UserRepository users;
    private final JobPostRepository jobs;
    private final NotificationService notifications;
    private final JobCompletionService completion;

    /** The caller saves the report and tells both sides the decision. */
    @Transactional
    public void confirm(Report r) {
        r.setStatus(ReportStatus.RESOLVED);
        boolean notPaid = ReportService.NOT_PAID.equals(r.getReason());
        if (notPaid) closeUnpaid(r);
        else closeGig(r.getJob());
        if (r.getTargetUser() == null) return;
        User target = users.findByIdForUpdate(r.getTargetUser().getId()).orElse(null);
        if (target == null) return;
        LocalDateTime now = ManilaTime.now();
        long strikes = 1 + reports.countByTargetUserIdAndTypeAndStatusAndReportedAtAfterAndIdNot(
            target.getId(), ReportType.GIG_REPORT, ReportStatus.RESOLVED, now.minusMonths(STRIKE_MONTHS), r.getId());
        String key = "strike:" + r.getId();
        if (strikes == 1) {
            notifications.notify(target, null, NotificationType.ACCOUNT, notPaid ? "Warning: unpaid gig" : "Warning: missed gig",
                (notPaid ? "A report that you did not pay a worker was confirmed. One more confirmed report" : "A no-show report about you was confirmed. One more")
                    + " in 6 months pauses your account for 7 days.", null, key);
            return;
        }
        target.setPausedUntil(now.plusDays(PAUSE_DAYS));
        users.save(target);
        notifications.notify(target, null, NotificationType.ACCOUNT, "Account paused for 7 days",
            "This is confirmed report number " + strikes + " in 6 months. You can finish what you already have, but not start anything new."
                + (strikes > 2 ? " Admin will decide if you can stay on wegotcha." : ""), null, key);
        if (strikes < 3) return;
        for (User admin : users.findByRole(Role.ADMIN)) {
            notifications.notify(admin, null, NotificationType.REPORT, "Decide on a ban",
                target.getFirstName() + " " + target.getLastName() + " has " + strikes + " confirmed reports in 6 months.",
                "/admin?tab=users", key + ":" + admin.getId());
        }
    }

    private void closeUnpaid(Report r) {
        JobPost j = jobs.findByIdForUpdate(r.getJob().getId()).orElseThrow();
        completion.closeUnpaid(j);
        notifications.notify(r.getReporter(), null, NotificationType.GIG, "No system fee for this gig",
            "Admin confirmed that you were not paid for \"" + j.getTitle() + "\", so wegotcha takes no fee. A fee already taken is back in your GigCoins.",
            "/jobs/" + j.getId(), "not-paid:" + r.getId());
    }

    /** Nobody met, so the gig is over and its fee is no longer held against the worker. */
    private void closeGig(JobPost reported) {
        if (reported == null) return;
        jobs.findByIdForUpdate(reported.getId())
            .filter(j -> j.getStatus() == JobStatus.IN_PROGRESS && j.getArrivedAt() == null)
            .ifPresent(j -> {
                j.setStatus(JobStatus.CANCELLED);
                j.setUpdatedAt(ManilaTime.now());
                jobs.save(j);
            });
    }
}
