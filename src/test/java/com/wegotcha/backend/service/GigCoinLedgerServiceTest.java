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
    @Mock com.wegotcha.backend.repository.OwedFeeRepository owedFees;
    @Mock com.wegotcha.backend.repository.JobPostRepository jobRepo;
    @InjectMocks GigCoinLedgerService ledger;

    private User withCoins(int coins) {
        return WalletStub.withCoins(userRepo, User.builder().id(5L).gigCoins(coins).build());
    }

    @Test
    void debitBeyondBalanceThrowsAndWritesNothing() {
        User u = withCoins(2);

        assertThrows(InsufficientGigCoinsException.class,
            () -> ledger.debitUser(u, 3, TransactionType.STANDARD_GIG_POST, "post", null, "test"));

        verify(txRepo, never()).save(any(GigCoinTransaction.class));
    }

    @Test
    void debitRecordsBalanceAfter() {
        User u = withCoins(10);

        int after = ledger.debitUser(u, 4, TransactionType.SCREENING_FEE, "screen", null, "test");

        assertEquals(6, after);
        assertEquals(6, u.getGigCoins());
        verify(txRepo).save(any(GigCoinTransaction.class));
    }

    @Test
    void debitNotifiesTheUserWithAmountReasonAndBalance() {
        User u = withCoins(10);

        ledger.debitUser(u, 4, TransactionType.SCREENING_FEE, "Screening fee", null, "test");

        verify(notifications).notify(eq(u), isNull(), eq(NotificationType.WALLET), eq("GigCoins deducted"),
            eq("4 GigCoins: Screening fee. Balance: 6."), eq("/top-up"), isNull());
    }

    @Test
    void failedDebitSendsNoNotification() {
        User u = withCoins(2);
        assertThrows(InsufficientGigCoinsException.class,
            () -> ledger.debitUser(u, 3, TransactionType.SCREENING_FEE, "x", null, "test"));
        verifyNoInteractions(notifications);
    }

    @Test
    void creditSendsNoDeductionNotification() {
        ledger.creditUser(withCoins(1), 4, TransactionType.GCASH_TOPUP, "top-up", null, "test");
        verifyNoInteractions(notifications);
    }
}
