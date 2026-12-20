package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.GigCoinTransaction;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.TransactionType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.exception.InsufficientGigCoinsException;
import com.wegotcha.backend.repository.GigCoinTransactionRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GigCoinLedgerServiceTest {

    @Mock UserRepository userRepo;
    @Mock GigCoinTransactionRepository txRepo;
    @Mock NotificationService notifications;
    @InjectMocks GigCoinLedgerService ledger;

    @Test
    void debitBeyondBalanceThrowsAndWritesNothing() {
        User u = User.builder().id(5L).gigCoins(2).build();

        assertThrows(InsufficientGigCoinsException.class,
            () -> ledger.debitUser(u, 3, TransactionType.STANDARD_GIG_POST, "post", null, "test"));

        verify(userRepo, never()).save(any());
        verify(txRepo, never()).save(any(GigCoinTransaction.class));
    }

    @Test
    void debitRecordsBalanceAfter() {
        User u = User.builder().id(5L).gigCoins(10).build();

        int after = ledger.debitUser(u, 4, TransactionType.SCREENING_FEE, "screen", null, "test");

        assertEquals(6, after);
        assertEquals(6, u.getGigCoins());
        verify(txRepo).save(any(GigCoinTransaction.class));
    }

    @Test
    void debitNotifiesTheUserWithAmountReasonAndBalance() {
        User u = User.builder().id(5L).gigCoins(10).build();

        ledger.debitUser(u, 4, TransactionType.SCREENING_FEE, "Screening fee", null, "test");

        verify(notifications).notify(eq(u), isNull(), eq(NotificationType.WALLET), eq("GigCoins deducted"),
            eq("4 GigCoins: Screening fee. Balance: 6."), eq("/top-up"), isNull());
    }

    @Test
    void failedDebitSendsNoNotification() {
        User u = User.builder().id(5L).gigCoins(2).build();
        assertThrows(InsufficientGigCoinsException.class,
            () -> ledger.debitUser(u, 3, TransactionType.SCREENING_FEE, "x", null, "test"));
        verifyNoInteractions(notifications);
    }

    @Test
    void creditSendsNoDeductionNotification() {
        ledger.creditUser(User.builder().id(5L).gigCoins(1).build(), 4, TransactionType.GCASH_TOPUP, "top-up", null, "test");
        verifyNoInteractions(notifications);
    }
}
