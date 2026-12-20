package com.wegotcha.backend.service;

import com.wegotcha.backend.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class NotificationPushListener {
    private final NotificationRepository notifications;
    private final PushService pushService;

    // Runs after the commit on another thread; the user association is EAGER, so findById's own read is enough.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCreated(NotificationCreatedEvent e) {
        notifications.findById(e.notificationId()).ifPresent(pushService::sendTo);
    }
}
