package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Reminds both sides before a gig, a service or a check-in, so fewer people forget.
 * Every window is wide and every reminder has its own key: a server that slept through the exact minute still sends it once.
 */
@Service
@RequiredArgsConstructor
public class ReminderService {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final LocalTime EVENING = LocalTime.of(18, 0), LATE = LocalTime.of(22, 0), MORNING = LocalTime.of(7, 0), NOON = LocalTime.of(12, 0);
    static final int SOON_MINUTES = 75;

    private final JobPostRepository jobs;
    private final ApplicationRepository applications;
    private final StayBookingRepository stays;
    private final NotificationService notifications;
    private final BusinessStaffService staff;

    @Scheduled(fixedRate = 1_800_000)
    @Transactional
    public void run() {
        remind(ManilaTime.now());
    }

    void remind(LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        boolean evening = !now.toLocalTime().isBefore(EVENING) && now.toLocalTime().isBefore(LATE);
        for (JobPost j : jobs.findStarting(now, now.plusMinutes(SOON_MINUTES))) {
            job(j, "soon", "Starts at " + TIME.format(j.getScheduledAt()));
        }
        if (evening) {
            for (JobPost j : jobs.findStarting(today.plusDays(1).atStartOfDay(), today.plusDays(2).atStartOfDay())) {
                job(j, "tomorrow", "Tomorrow at " + TIME.format(j.getScheduledAt()));
            }
            for (StayBooking b : stays.findArriving(today.plusDays(1))) stay(b, "tomorrow", "Check-in is tomorrow");
            // Without Complete the gig stays open for good and nobody can rate. Asked on the day of the work and the day after.
            for (JobPost j : jobs.findWaitingToBeCompleted(today.minusDays(1).atStartOfDay(), now.minusHours(2))) finished(j, today);
        }
        if (!now.toLocalTime().isBefore(MORNING) && now.toLocalTime().isBefore(NOON)) {
            for (StayBooking b : stays.findArriving(today)) stay(b, "today", "Check-in is today");
        }
    }

    /** The time is part of the key, so a gig moved to another time is reminded again. */
    private void job(JobPost j, String when, String title) {
        User worker = applications.findById(j.getAcceptedApplicationId()).map(Application::getApplicant).orElse(null);
        if (worker == null) return;
        String key = "remind-" + when + ":" + j.getId() + ":" + j.getScheduledAt();
        String link = "/jobs/" + j.getId();
        String body = "\"" + j.getTitle() + "\"";
        notifications.notify(j.getPoster(), null, NotificationType.GIG, title, body + " with " + worker.getFirstName() + ". Have your arrival code ready.", link, key);
        String forWorker = body + " for " + j.getPoster().getFirstName() + (j.getBarangay() == null || j.getBarangay().isBlank() ? "" : ", " + j.getBarangay()) + ". Ask for the arrival code when you get there.";
        notifications.notify(worker, null, NotificationType.GIG, title, forWorker, link, key);
        if (j.getSourceType() == GigSourceType.SERVICE) {
            staff.alertStaff(BusinessKind.SERVICE, j.getTargetProviderId(), null, NotificationType.SERVICE, title, forWorker, key);
        }
    }

    private void finished(JobPost j, LocalDate today) {
        notifications.notify(j.getPoster(), null, NotificationType.GIG, "Is the work done?",
            "If \"" + j.getTitle() + "\" is finished, open it and mark it as completed. If not, tap Not finished yet. It closes by itself after 3 days.",
            "/jobs/" + j.getId(), "remind-complete:" + j.getId() + ":" + today);
    }

    private void stay(StayBooking b, String when, String title) {
        Property p = b.getProperty();
        String key = "remind-stay-" + when + ":" + b.getId() + ":" + b.getCheckIn();
        String from = p.getCheckInTime() == null ? "" : " from " + TIME.format(p.getCheckInTime());
        notifications.notify(b.getGuest(), null, NotificationType.STAY, title, p.getName() + from + ". Have your check-in code ready.",
            "/explore?tab=properties&pill=mine", key);
        String forHost = b.getGuest().getFirstName() + " arrives at " + p.getName() + from + ". Ask for the check-in code.";
        notifications.notify(p.getOwner(), null, NotificationType.STAY, title, forHost, "/explore?tab=properties&pill=incoming", key);
        staff.alertStaff(BusinessKind.PROPERTY, p.getId(), null, NotificationType.STAY, title, forHost, key);
    }
}
