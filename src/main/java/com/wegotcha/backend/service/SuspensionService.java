package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.OpenWorkDTO;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** What happens to someone's open work when an admin suspends them. Nothing comes back when the suspension is lifted. */
@Service
@RequiredArgsConstructor
public class SuspensionService {
    static final String WHY = "One of the accounts was suspended.", STORE_OFF = "Admin turned off this store.", SERVICE_OFF = "Admin turned off this service.";

    private final JobPostRepository jobs;
    private final ApplicationRepository applications;
    private final MerchantOrderRepository orders;
    private final StayBookingRepository stays;
    private final PartnerRiderRepository riders;
    private final MerchantOrderService orderService;
    private final RiderOrderReleaser releaser;
    private final StayLifecycleService stayService;
    private final ApplicationExits exits;
    private final GigCoinLedgerService ledger;
    private final SystemSettingsService settings;
    private final ChatNotificationService notices;

    /** What the admin sees before they decide. */
    @Transactional(readOnly = true)
    public List<OpenWorkDTO> openWork(Long userId) {
        List<OpenWorkDTO> out = new ArrayList<>();
        for (Long id : orders.findOpenIdsForUser(userId)) {
            MerchantOrder o = orders.findById(id).orElseThrow();
            String role = o.getClient().getId().equals(userId) ? "CLIENT" : o.getMerchant().getOwner().getId().equals(userId) ? "STORE" : "RIDER";
            boolean started = o.getResumeStatus() != null || !OPEN_ORDER.contains(o.getStatus()) || (role.equals("RIDER") && o.getPaymentSubmittedAt() != null);
            out.add(new OpenWorkDTO("ORDER", id, o.getMerchant().getName(), role, started));
        }
        for (Long id : stays.findOpenIdsForUser(userId)) {
            StayBooking b = stays.findById(id).orElseThrow();
            out.add(new OpenWorkDTO("STAY", id, b.getProperty().getName(), b.getGuest().getId().equals(userId) ? "GUEST" : "HOST", StayLifecycleService.started(b)));
        }
        for (Long id : jobs.findOpenIdsForUser(userId)) {
            JobPost j = jobs.findById(id).orElseThrow();
            out.add(new OpenWorkDTO("GIG", id, j.getTitle(), j.getPoster().getId().equals(userId) ? "CLIENT" : "WORKER", started(j)));
        }
        return out;
    }

    private static final java.util.Set<MerchantOrderStatus> OPEN_ORDER = java.util.EnumSet.of(
        MerchantOrderStatus.PENDING_MERCHANT, MerchantOrderStatus.SEARCHING_RIDER, MerchantOrderStatus.PENDING_PAYMENT);

    /** Once both were asked if it happened, it may have: an admin decides, not the suspension. */
    private static boolean started(JobPost j) {
        return j.getStatus() == JobStatus.IN_PROGRESS && (j.getArrivedAt() != null || j.waitsForAnswer() || j.getHappenedAsks() > 0);
    }

    /** Ids first, so each record is read fresh under its own lock. */
    @Transactional
    public void stopWork(User u) {
        Long userId = u.getId();
        // The client did nothing wrong, so an order that only lost its rider goes to another one.
        riders.findByUserId(userId).ifPresent(r -> releaser.releasePrePayment(r.getId()));
        for (Long id : orders.findOpenIdsForUser(userId)) {
            MerchantOrder o = orders.findByIdForUpdate(id).orElseThrow();
            if (!AccountDeletionService.ACTIVE_ORDER_STATUSES.contains(o.getStatus())) continue;
            if (o.getClient().getId().equals(userId) || o.getMerchant().getOwner().getId().equals(userId)) orderService.stopForSuspension(o);
            else orderService.markSuspended(o);
        }
        for (Long id : stays.findOpenIdsForUser(userId)) stayService.stopForSuspension(id, userId);
        for (Long id : jobs.findOpenIdsForUser(userId)) stopGig(jobs.findByIdForUpdate(id).orElseThrow(), u);
    }

    private void stopGig(JobPost j, User u) {
        if (j.getStatus() != JobStatus.OPEN && j.getStatus() != JobStatus.IN_PROGRESS) return;
        if (started(j)) {
            if (j.getFlaggedAt() == null) j.flag(JobPost.SUSPENDED);
            jobs.save(j);
            return;
        }
        List<Application> all = applications.findByJobId(j.getId());
        if (!j.getPoster().getId().equals(u.getId()) && j.getStatus() == JobStatus.OPEN) {
            all.stream().filter(a -> a.getApplicant().getId().equals(u.getId())
                    && a.getStatus() != ApplicationStatus.REJECTED && a.getStatus() != ApplicationStatus.CANCELLED)
                .forEach(a -> exits.withdrawOpen(a, j));
            return;
        }
        cancelGig(j, all, WHY, u.getId());
    }

    /** An admin turned off a store: requests it has not answered end now. Work it accepted goes on. */
    @Transactional
    public void stopStore(Long merchantId) {
        for (Long id : orders.findUnansweredIds(merchantId)) orderService.cancelUnanswered(orders.findByIdForUpdate(id).orElseThrow());
    }

    /** The same for a service and its bookings. */
    @Transactional
    public void stopService(Long providerId) {
        for (Long id : jobs.findOpenServiceBookingIds(providerId)) {
            JobPost j = jobs.findByIdForUpdate(id).orElseThrow();
            if (j.getStatus() == JobStatus.OPEN) cancelGig(j, applications.findByJobId(id), SERVICE_OFF, null);
        }
    }

    private void cancelGig(JobPost j, List<Application> all, String why, Long except) {
        int refund = ServiceFee.postRefund(j, () -> !all.isEmpty(), settings);
        if (refund > 0) {
            ledger.creditUser(j.getPoster(), refund, TransactionType.GIG_CANCEL_REFUND, "Gig cancellation refund for gig #" + j.getId(), j, "system");
        }
        j.setStatus(JobStatus.CANCELLED);
        j.setUpdatedAt(ManilaTime.now());
        jobs.save(j);
        all.stream().filter(a -> !Objects.equals(a.getApplicant().getId(), except)).forEach(a -> notices.postGigCancelledNotice(a, why));
        if (!j.getPoster().getId().equals(except)) notices.postAdminCancelledGig(j, why);
    }
}
