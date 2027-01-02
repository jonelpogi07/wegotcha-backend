package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.IdCheckStatus;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.PartnerRiderStatus;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.TopupStatus;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Reminds admins about work that is still waiting. AdminAlerts tells them once when it arrives; this is the second call.
 * Waiting items are counted into one alert, and the key stops the same alert from going out again.
 */
@Service
@RequiredArgsConstructor
public class AdminReminderService {
    /** The Terms promise an answer to a report within this many days. */
    static final int ANSWER_DAYS = 7;
    static final int FIRST_CALL_DAYS = 3, URGENT_DAYS = 5, TOPUP_HOURS = 6, ID_HOURS = 20;
    private static final int OPEN = 8, NOON = 12, HALF = 14, CLOSE = 22;

    private final ReportRepository reports;
    private final GigcoinTopupRequestRepository topups;
    private final IdCheckRepository idChecks;
    private final MerchantOrderRepository orders;
    private final StayBookingRepository stays;
    private final JobPostRepository gigs;
    private final PhoneCodeRepository phones;
    private final MerchantRepository stores;
    private final ServiceProviderRepository providers;
    private final PropertyRepository properties;
    private final PartnerRiderRepository riders;
    private final UserRepository users;
    private final NotificationService notifications;

    @Scheduled(fixedRate = 1_800_000)
    @Transactional
    public void run() {
        remind(ManilaTime.now());
    }

    void remind(LocalDateTime now) {
        int hour = now.getHour();
        if (hour < OPEN || hour >= CLOSE) return;
        // Twice a day at most, so what became late after the morning alert is not left until tomorrow.
        String half = now.toLocalDate() + (hour < HALF ? ":am" : ":pm");
        if (hour < NOON) summary(now);
        oldReports(now, half);
        long paid = topups.countByStatusAndCreatedAtBefore(TopupStatus.PENDING, now.minusHours(TOPUP_HOURS));
        if (paid > 0) tell("Top-ups still waiting", count(paid, "GigCoin payment") + " waiting for more than 6 hours.", "topups", "late-topups:" + half);
        long ids = idChecks.countByStatusAndCreatedAtBefore(IdCheckStatus.PENDING, now.minusHours(ID_HOURS));
        if (ids > 0) tell("IDs still waiting", count(ids, "ID") + " waiting for almost a day or more. We tell people it takes about 24 hours.", "ids", "late-ids:" + half);
    }

    private void oldReports(LocalDateTime now, String half) {
        long old = reports.countWaitingSince(now.minusDays(FIRST_CALL_DAYS));
        if (old == 0) return;
        long late = reports.countWaitingSince(now.minusDays(ANSWER_DAYS));
        long urgent = late > 0 ? 0 : reports.countWaitingSince(now.minusDays(URGENT_DAYS));
        if (late > 0) tell("Reports are overdue", count(late, "report") + " waiting for 7 days or more. We promised an answer within 7 days.", "todo", "late-reports:7:" + half);
        else if (urgent > 0) tell("Urgent: old reports", count(urgent, "report") + " waiting for 5 days or more. Answer within 2 days.", "todo", "late-reports:5:" + half);
        else tell("Reports still waiting", count(old, "report") + " waiting for 3 days or more.", "todo", "late-reports:3:" + now.toLocalDate());
    }

    private void summary(LocalDateTime now) {
        List<String> waiting = new ArrayList<>();
        add(waiting, reports.countWaitingDisputes() + reports.countWaitingComplaints(), "report");
        add(waiting, orders.countToCheck(), "order");
        add(waiting, stays.countByFlaggedAtIsNotNull(), "stay");
        add(waiting, gigs.countByFlaggedAtIsNotNull(), "gig");
        add(waiting, topups.countByStatus(TopupStatus.PENDING), "top-up");
        add(waiting, idChecks.countByStatus(IdCheckStatus.PENDING), "ID");
        add(waiting, phones.countToSend(), "phone number");
        add(waiting, stores.countByIsVerifiedFalseAndIsActiveTrue() + providers.countByIsVerifiedFalseAndIsActiveTrue()
                + properties.countByIsVerifiedFalseAndIsActiveTrue() + riders.countByStatus(PartnerRiderStatus.PENDING_ADMIN), "new partner");
        if (!waiting.isEmpty()) tell("Waiting for you today", String.join(", ", waiting) + ".", "todo", "admin-summary:" + now.toLocalDate());
    }

    private static void add(List<String> list, long n, String what) {
        if (n > 0) list.add(n + " " + what + (n == 1 ? "" : "s"));
    }

    private static String count(long n, String what) {
        return n + " " + what + (n == 1 ? " is" : "s are");
    }

    private void tell(String title, String body, String tab, String key) {
        for (User admin : users.findByRole(Role.ADMIN)) {
            if (Boolean.FALSE.equals(admin.getEnabled())) continue;
            notifications.notify(admin, null, NotificationType.ACCOUNT, title, body, "/admin?tab=" + tab, key);
        }
    }
}
