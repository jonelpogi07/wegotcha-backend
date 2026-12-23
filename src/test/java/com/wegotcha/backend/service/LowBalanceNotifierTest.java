package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.NotificationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LowBalanceNotifierTest {
    private final NotificationRepository repo = mock(NotificationRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
    private final LowBalanceNotifier notifier = new LowBalanceNotifier(repo, notifications, tm);
    private final User partner = User.builder().id(5L).build();

    LowBalanceNotifierTest() {
        when(tm.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }

    @AfterEach
    void clean() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void sendsOneWalletNotificationLinkingToTopUp() {
        notifier.refused(partner, "orders", "A customer tried to order from Ana Store");
        verify(notifications).notify(eq(partner), isNull(), eq(NotificationType.WALLET), eq("Low GigCoin balance"),
            eq("A customer tried to order from Ana Store but your GigCoins are not enough to pay the system fee charged on completion. Top up to keep receiving orders."),
            eq("/top-up"), startsWith("low-balance:"));
    }

    @Test
    void throttledWhenOneWasSentInTheLastHour() {
        when(repo.existsByUserIdAndEventKeyStartingWithAndCreatedAtAfter(eq(5L), eq("low-balance:"), any(LocalDateTime.class)))
            .thenReturn(true);
        notifier.refused(partner, "bookings", "A guest tried to book Villa");
        verify(notifications, never()).notify(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void writtenAfterTheRefusingTransactionRollsBack() {
        TransactionSynchronizationManager.initSynchronization();
        notifier.refused(partner, "bookings", "A guest tried to book Villa");
        verify(notifications, never()).notify(any(), any(), any(), any(), any(), any(), any()); // not inside the doomed tx
        for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
            s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }
        verify(notifications).notify(eq(partner), isNull(), eq(NotificationType.WALLET), eq("Low GigCoin balance"),
            any(), eq("/top-up"), any());
        verify(tm).getTransaction(argThat(d -> d.getPropagationBehavior()
            == org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    }

    @Test
    void aFailingNotificationNeverBreaksTheCaller() {
        doThrow(new IllegalStateException("db down")).when(notifications).notify(any(), any(), any(), any(), any(), any(), any());
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> notifier.refused(partner, "orders", "x"));
    }
}
