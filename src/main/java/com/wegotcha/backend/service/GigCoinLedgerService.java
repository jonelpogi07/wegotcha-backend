package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.exception.InsufficientGigCoinsException;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GigCoinLedgerService {
    private final UserRepository userRepo;
    private final GigCoinTransactionRepository txRepo;
    private final NotificationService notifications;

    @Transactional
    public int creditUser(User user, int amount, TransactionType type, String description, JobPost job, String actor) {
        int updated = change(user, amount);
        record(user, null, null, type, amount, updated, description, job, actor);
        return updated;
    }

    /** Callers may take what is left after a refusal, so the refusal must not undo their work. */
    @Transactional(noRollbackFor = InsufficientGigCoinsException.class)
    public int debitUser(User user, int amount, TransactionType type, String description, JobPost job, String actor) {
        return debitUser(user, amount, type, description, job, actor, "/top-up");
    }

    @Transactional(noRollbackFor = InsufficientGigCoinsException.class)
    public int debitUser(User user, int amount, TransactionType type, String description, JobPost job, String actor, String link) {
        int updated = change(user, -amount);
        record(user, null, null, type, -amount, updated, description, job, actor);
        // Same transaction as the debit; the push goes out after commit. The user is leaving on account deletion.
        if (!"account-deletion".equals(actor)) {
            notifications.notify(user, null, NotificationType.WALLET, "GigCoins deducted",
                amount + " GigCoin" + (amount == 1 ? "" : "s") + ": " + description + ". Balance: " + updated + ".",
                link, null);
        }
        return updated;
    }

    private int change(User user, int amount) {
        boolean done = userRepo.changeGigCoins(user.getId(), amount) == 1;
        int balance = userRepo.gigCoinsOf(user.getId());
        user.setGigCoins(balance);
        if (!done) throw new InsufficientGigCoinsException(balance, -amount);
        return balance;
    }

    private void record(User user, Merchant merchant, ServiceProvider provider, TransactionType type,
                        int amount, int balanceAfter, String description, JobPost job, String actor) {
        txRepo.save(GigCoinTransaction.builder()
            .user(user).merchant(merchant).serviceProvider(provider)
            .type(type).amount(amount).balanceAfter(balanceAfter)
            .description(description).job(job).createdBy(actor).build());
    }
}
