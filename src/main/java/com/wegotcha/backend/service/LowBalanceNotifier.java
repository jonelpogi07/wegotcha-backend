package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells a partner their booking/order was refused for a low GigCoin balance. The refusal throws a 409, so the
 * notification is written in its own transaction after the caller's one has finished (a REQUIRES_NEW insert while
 * the caller still holds a row lock on the same user would deadlock on the FK check). Throttled in the DB.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LowBalanceNotifier {
    static final String KEY_PREFIX = "low-balance:";
    static final int THROTTLE_MINUTES = 60;

    private final NotificationRepository notificationRepo;
    private final NotificationService notifications;
    private final PlatformTransactionManager txManager;

    /** @param kind what the partner is missing out on: "orders" or "bookings". */
    public void refused(User partner, String kind, String what) {
        String title = "Low GigCoin balance";
        String body = what + " but your GigCoins are not enough to pay the system fee charged on completion. Top up to keep receiving " + kind + ".";
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) { send(partner, title, body); }
            });
        } else {
            send(partner, title, body);
        }
    }

    void send(User partner, String title, String body) {
        try {
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            tx.executeWithoutResult(s -> {
                if (notificationRepo.existsByUserIdAndEventKeyStartingWithAndCreatedAtAfter(
                        partner.getId(), KEY_PREFIX, ManilaTime.now().minusMinutes(THROTTLE_MINUTES))) return;
                notifications.notify(partner, null, NotificationType.WALLET, title, body, "/top-up",
                        KEY_PREFIX + System.currentTimeMillis());
            });
        } catch (RuntimeException e) {
            log.warn("Couldn't send low-balance notification to user {}", partner.getId(), e); // never turn a 409 into a 500
        }
    }
}
