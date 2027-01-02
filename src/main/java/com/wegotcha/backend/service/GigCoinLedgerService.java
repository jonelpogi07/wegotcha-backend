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
    private final OwedFeeRepository owedFees;
    private final JobPostRepository jobRepo;

    @Transactional
    public int creditUser(User user, int amount, TransactionType type, String description, JobPost job, String actor) {
        int updated = change(user, amount);
        record(user, null, null, type, amount, updated, description, job, actor);
        return collectOwed(user, updated);
    }

    /** New GigCoins pay old fees first. The credit above holds the wallet row, so nobody else collects at the same time. */
    private int collectOwed(User user, int balance) {
        for (OwedFee owed : owedFees.findByUserIdOrderByIdAsc(user.getId())) {
            int take = Math.min(balance, owed.getAmount());
            if (take <= 0) break;
            balance = debitUser(user, take, owed.getType(), owed.getDescription() + " (owed)", jobRepo.findById(owed.getJobId() == null ? 0L : owed.getJobId()).orElse(null), "system");
            if (take == owed.getAmount()) {
                owedFees.delete(owed);
            } else {
                owed.setAmount(owed.getAmount() - take);
                owedFees.save(owed);
            }
        }
        return balance;
    }

    /** Takes a system fee for work that is already done, so a low balance never blocks it: the missing part is owed. The caller holds the user lock. */
    @Transactional
    public void chargeFee(User user, int fee, TransactionType type, String description, JobPost job, String link) {
        int take = Math.min(fee, Math.max(0, userRepo.gigCoinsOf(user.getId())));
        if (take > 0) debitUser(user, take, type, description + (take < fee ? " (partial - insufficient balance)" : ""), job, "system", link);
        if (take == fee) return;
        owedFees.save(OwedFee.builder().userId(user.getId()).amount(fee - take).type(type).description(description).jobId(job == null ? null : job.getId()).build());
        notifications.notify(user, null, NotificationType.WALLET, "You owe GigCoins",
            "Your balance did not cover a system fee, so you owe " + owedFees.sumByUserId(user.getId())
                + " GigCoins. Your next GigCoins pay it first. You can't take new paid work until then.", "/top-up", null);
    }

    /** Gives back what the worker really paid for this gig and drops what they still owe for it. */
    @Transactional
    public void returnWorkerFee(JobPost job) {
        owedFees.deleteByJobId(job.getId()); // first, or the credit below would pay this same fee
        owedFees.flush();
        var paid = txRepo.findByJobIdAndTypeIn(job.getId(), java.util.List.of(TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING, TransactionType.COMPLETION_DEDUCTION_SERVICE,
            TransactionType.REPORT_REFUND)); // counts what was already returned
        int total = -paid.stream().mapToInt(GigCoinTransaction::getAmount).sum();
        if (total > 0) creditUser(paid.get(0).getUser(), total, TransactionType.REPORT_REFUND, "System fee returned for gig #" + job.getId() + " (not paid)", job, "system");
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
