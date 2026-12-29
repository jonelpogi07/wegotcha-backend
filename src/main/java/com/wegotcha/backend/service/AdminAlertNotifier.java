package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class AdminAlertNotifier {
    private final UserRepository users;
    private final NotificationService notifications;

    // After the commit on another thread, so a failed alert can never undo or slow the user's request.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAlert(AdminAlerts.Alert a) {
        String name = a.userId() == null ? "Someone"
                : users.findById(a.userId()).map(u -> (u.getFirstName() + " " + u.getLastName()).trim()).orElse("Someone");
        for (User admin : users.findByRole(Role.ADMIN)) {
            if (Boolean.FALSE.equals(admin.getEnabled())) continue;
            notifications.notify(admin, null, NotificationType.ACCOUNT, a.title(), name + " " + a.what(), a.link(), a.key());
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReportReceived(AdminAlerts.ReportReceived r) {
        users.findById(r.reporterId()).ifPresent(u -> notifications.notify(u, null, NotificationType.REPORT, "We got your report",
                "We will answer within " + AdminReminderService.ANSWER_DAYS + " days.", null, "report-received:" + r.reportId()));
    }
}
