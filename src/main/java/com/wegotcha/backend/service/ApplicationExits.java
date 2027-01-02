package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What must be put right on the gig when an application ends. The caller holds the gig lock. */
@Service
@RequiredArgsConstructor
public class ApplicationExits {
    private final ApplicationRepository appRepo;
    private final JobPostRepository jobRepo;
    private final UserRepository userRepo;
    private final GigCoinLedgerService ledger;
    private final SystemSettingsService settings;
    private final ChatNotificationService chatNotificationService;

    /** Ends an application that is not hired yet. */
    @Transactional
    public void withdrawOpen(Application a, JobPost job) {
        a.setStatus(ApplicationStatus.CANCELLED);
        // Declining the poster's counteroffer rejects it; otherwise the gigster withdraws their own price.
        a.closeOffer(a.getOfferStatus() == OfferStatus.PENDING_APPLICANT ? OfferEntry.Status.REJECTED : OfferEntry.Status.WITHDRAWN);
        boolean budgetRestored = restoreBudget(a, job);
        appRepo.save(a);
        decrementApplicantCount(job);
        if (!closeDeclinedBooking(a, job) && budgetRestored) chatNotificationService.postOfferEndedNotice(a, false);
    }

    /** Reverts the gig budget to the pre-quotation amount when a quotation offer dies while the gig is still open. */
    @Transactional
    public boolean restoreBudget(Application app, JobPost job) {
        if (app.getAgreedFromAmount() == null
                || job.getStatus() != JobStatus.OPEN
                || job.getAcceptedApplicationId() != null) {
            return false;
        }
        job.setAmount(app.getAgreedFromAmount());
        syncServiceFee(job);
        job.setUpdatedAt(ManilaTime.now());
        jobRepo.save(job);
        app.setAgreedFromAmount(null);
        return true;
    }

    /** Provider service jobs keep a saved service fee that must match the agreed rate. */
    public static void syncServiceFee(JobPost job) {
        if (job.getSourceType() != GigSourceType.SERVICE || job.getTargetProviderId() == null) return;
        int percent = ServiceFee.percent(job.getPlatformFeePercent());
        double amount = job.getAmount() == null ? 0 : job.getAmount();
        job.setPlatformFeePercent(percent);
        job.setPlatformFee((double) ServiceFee.amount(amount, percent));
    }

    @Transactional
    public void decrementApplicantCount(JobPost job) {
        if (job.getApplicantCount() != null && job.getApplicantCount() > 0) {
            job.setApplicantCount(job.getApplicantCount() - 1);
            jobRepo.save(job);
        }
    }

    /**
     * A direct booking has one provider or gigster: when they say no, close it, give the client their GigCoins back and tell them.
     * False for ordinary gigs, and when the client's own cancel got there first.
     */
    @Transactional
    public boolean closeDeclinedBooking(Application a, JobPost job) {
        boolean direct = job.getSourceType() == GigSourceType.SERVICE ? job.getTargetProviderId() != null : job.getTargetGigsterId() != null;
        if (!direct || jobRepo.findStatusById(job.getId()) != JobStatus.OPEN) return false;
        int refund = ServiceFee.postCost(job, settings);
        if (refund > 0) {
            User client = userRepo.findByIdForUpdate(job.getPoster().getId()).orElse(job.getPoster());
            ledger.creditUser(client, refund, TransactionType.GIG_CANCEL_REFUND,
                "Declined booking refund for gig #" + job.getId(), job, "system");
        }
        job.setStatus(JobStatus.CANCELLED);
        job.setDeclinedAt(ManilaTime.now());
        job.setUpdatedAt(ManilaTime.now());
        jobRepo.save(job);
        chatNotificationService.postBookingDeclinedNotice(a, refund);
        return true;
    }
}
