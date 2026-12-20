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
        int updated = (user.getGigCoins() == null ? 0 : user.getGigCoins()) + amount;
        user.setGigCoins(updated);
        userRepo.save(user);
        record(user, null, null, type, amount, updated, description, job, actor);
        return updated;
    }

    @Transactional
    public int debitUser(User user, int amount, TransactionType type, String description, JobPost job, String actor) {
        return debitUser(user, amount, type, description, job, actor, "/top-up");
    }

    @Transactional
    public int debitUser(User user, int amount, TransactionType type, String description, JobPost job, String actor, String link) {
        int current = user.getGigCoins() == null ? 0 : user.getGigCoins();
        if (current < amount) throw new InsufficientGigCoinsException(current, amount);
        int updated = current - amount;
        user.setGigCoins(updated);
        userRepo.save(user);
        record(user, null, null, type, -amount, updated, description, job, actor);
        // Same transaction as the debit; the push goes out after commit. The user is leaving on account deletion.
        if (!"account-deletion".equals(actor)) {
            notifications.notify(user, null, NotificationType.WALLET, "GigCoins deducted",
                amount + " GigCoin" + (amount == 1 ? "" : "s") + ": " + description + ". Balance: " + updated + ".",
                link, null);
        }
        return updated;
    }

    private void record(User user, Merchant merchant, ServiceProvider provider, TransactionType type,
                        int amount, int balanceAfter, String description, JobPost job, String actor) {
        txRepo.save(GigCoinTransaction.builder()
            .user(user).merchant(merchant).serviceProvider(provider)
            .type(type).amount(amount).balanceAfter(balanceAfter)
            .description(description).job(job).createdBy(actor).build());
    }
}
