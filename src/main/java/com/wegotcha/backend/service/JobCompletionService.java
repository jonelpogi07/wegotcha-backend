package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** The one place a gig becomes COMPLETED: counters and completion fee. */
@Service
public class JobCompletionService {
    private final JobPostRepository jobRepo;
    private final UserRepository userRepo;
    private final MerchantRepository merchantRepo;
    private final ServiceProviderRepository serviceProviderRepo;
    private final GigCoinLedgerService gigCoinLedgerService;
    private final SystemSettingsService settingsService;
    private final ApplicationRepository applicationRepo;

    public JobCompletionService(JobPostRepository jobRepo, UserRepository userRepo, MerchantRepository merchantRepo,
                                ServiceProviderRepository serviceProviderRepo, GigCoinLedgerService gigCoinLedgerService,
                                SystemSettingsService settingsService, ApplicationRepository applicationRepo) {
        this.applicationRepo = applicationRepo;
        this.settingsService = settingsService;
        this.jobRepo = jobRepo;
        this.userRepo = userRepo;
        this.merchantRepo = merchantRepo;
        this.serviceProviderRepo = serviceProviderRepo;
        this.gigCoinLedgerService = gigCoinLedgerService;
    }

    public static void requireStarted(JobPost job) {
        if (job.getStatus() != JobStatus.IN_PROGRESS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a gig in progress can be completed");
        }
        if (job.getArrivedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Use the client's arrival code first, then complete the gig");
        }
    }

    /** Caller holds the gig row lock. Already COMPLETED is a no-op so double taps never pay twice. Actor is null for auto-complete. */
    @Transactional
    public void complete(JobPost job, User actor) {
        if (job.getStatus() == JobStatus.COMPLETED) return;
        requireStarted(job);
        if (!Boolean.TRUE.equals(job.getGigCoinCompletionProcessed())) {
            if (job.hoursMissing()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Write how many hours the work took, from 0.5 to 500");
            if (jobRepo.hasOpenNotPaidReport(job.getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The worker reported that they were not paid. Admin decides first.");
            }
        }
        job.setStatus(JobStatus.COMPLETED);
        job.setUpdatedAt(ManilaTime.now());
        jobRepo.save(job);
        incrementCompletedGigs(job);
        processCompletionDeduction(job);
    }

    /** An admin confirmed that the worker was not paid: no fee, or the fee back. Caller holds the gig row lock. */
    @Transactional
    public void closeUnpaid(JobPost job) {
        if (job.getStatus() == JobStatus.COMPLETED) {
            gigCoinLedgerService.returnWorkerFee(job);
        } else if (job.getStatus() == JobStatus.IN_PROGRESS) {
            if (job.getSourceType() != GigSourceType.MERCHANT) job.setGigCoinCompletionProcessed(true); // a store pays its own fee
            complete(job, null);
        }
    }

    private int merchantFee(Merchant merchant) {
        return merchant.getCompletionGigCoinsDeduction() == null ? 0 : merchant.getCompletionGigCoinsDeduction();
    }

    /** The gigster booked directly, or else the one whose application was accepted. */
    private Long hiredGigsterId(JobPost job) {
        return job.getTargetGigsterId() != null ? job.getTargetGigsterId()
            : applicationRepo.findFirstByJobIdAndStatus(job.getId(), ApplicationStatus.ACCEPTED)
                .map(a -> a.getApplicant().getId()).orElse(null);
    }

    private void incrementCompletedGigs(JobPost job) {
        User poster = userRepo.findByIdForUpdate(job.getPoster().getId()).orElse(null);
        if (poster != null && poster.getCompletedGigs() != null) {
            poster.setCompletedGigs(poster.getCompletedGigs() + 1);
            userRepo.save(poster);
        }

        // Increment for the assigned gigster
        Long gigsterId = hiredGigsterId(job);
        if (gigsterId == null && job.getSourceType() == GigSourceType.SERVICE && job.getTargetProviderId() != null) {
            // For service bookings, find the service provider owner
            var providerOpt = serviceProviderRepo.findById(job.getTargetProviderId());
            if (providerOpt.isPresent()) {
                gigsterId = providerOpt.get().getOwner().getId();
            }
        }
        if (gigsterId != null && !gigsterId.equals(job.getPoster().getId())) {
            User gigster = userRepo.findByIdForUpdate(gigsterId).orElse(null);
            if (gigster != null && gigster.getCompletedGigs() != null) {
                gigster.setCompletedGigs(gigster.getCompletedGigs() + 1);
                userRepo.save(gigster);
            }
        }
    }

    private void processCompletionDeduction(JobPost job) {
        if (Boolean.TRUE.equals(job.getGigCoinCompletionProcessed())) return;

        if (job.getSourceType() == GigSourceType.MERCHANT) {
            Merchant merchant = job.getTargetProviderId() != null
                ? merchantRepo.findByIdForUpdate(job.getTargetProviderId()).orElse(null)
                : merchantRepo.findByOwnerId(job.getPoster().getId()).orElse(null);
            if (merchant != null) {
                int deduction = merchantFee(merchant);
                if (deduction > 0) {
                    User owner = userRepo.findByIdForUpdate(merchant.getOwner().getId()).orElse(null);
                    if (owner != null) {
                        gigCoinLedgerService.chargeFee(owner, deduction, TransactionType.COMPLETION_DEDUCTION_MERCHANT,
                            "Service fee for gig #" + job.getId() + " (" + merchant.getName() + ")", job, "/top-up");
                    }
                }
            }
        } else if (job.getSourceType() == GigSourceType.SERVICE) {
            ServiceProvider provider = job.getTargetProviderId() != null
                ? serviceProviderRepo.findByIdForUpdate(job.getTargetProviderId()).orElse(null)
                : null;
            if (provider != null) {
                int percent = ServiceFee.percent(provider.getCompletionFeePercent());
                double savedFee = job.getPlatformFee() == null ? 0 : job.getPlatformFee();
                int deduction = savedFee > 0
                    ? (int) savedFee
                    : (job.getAmount() == null ? 0 : ServiceFee.amount(job.getAmount(), percent));
                if (deduction > 0) {
                    User owner = userRepo.findByIdForUpdate(provider.getOwner().getId()).orElse(null);
                    if (owner != null) {
                        gigCoinLedgerService.chargeFee(owner, deduction, TransactionType.COMPLETION_DEDUCTION_SERVICE,
                            "Service fee for gig #" + job.getId() + " (" + provider.getName() + ")", job, "/top-up");
                    }
                }
            }
        } else {
            // Direct gigster booking or applicant gig: the hired gigster pays a percent of the agreed price, the client pays nothing.
            Long gigsterId = hiredGigsterId(job);
            // A poster who already paid the old screening fee for this gig isn't charged twice through the gigster.
            boolean posterPaidScreening = job.getScreeningFeePaid() != null && job.getScreeningFeePaid() > 0;
            if (gigsterId != null && !posterPaidScreening) chargeGigsterFee(job, gigsterId);
        }

        job.setGigCoinCompletionProcessed(true);
        jobRepo.save(job);
    }

    private void chargeGigsterFee(JobPost job, Long gigsterId) {
        int fee = ServiceFee.gigster(job, settingsService.getOrCreate());
        User gigster = fee > 0 ? userRepo.findByIdForUpdate(gigsterId).orElse(null) : null;
        if (gigster == null) return;
        gigCoinLedgerService.chargeFee(gigster, fee, TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING,
            "Gigster fee for gig #" + job.getId(), job, "/top-up");
    }
}
