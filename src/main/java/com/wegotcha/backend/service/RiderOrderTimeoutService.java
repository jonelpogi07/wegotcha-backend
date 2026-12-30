package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.FlaggedRiderOrdersDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deadline and stale-order sweep for Delivery orders. Selection only: transitions reuse the order services'
 * helpers, and every write is a status-guarded UPDATE or runs on a row-locked candidate, so a user acting at the same
 * moment is never overwritten. Each rule is idempotent.
 */
@Service
@RequiredArgsConstructor
public class RiderOrderTimeoutService {
    public static final String RIDER_NOT_CONFIRMING = "RIDER_NOT_CONFIRMING";
    public static final String RIDER_STALE = "RIDER_STALE";
    public static final String RIDER_FEE_UNPAID = "RIDER_FEE_UNPAID";
    /** Hours a READY_FOR_PICKUP online order may wait for the store to hand over the fee before admin hears of it. */
    static final int RIDER_FEE_GRACE_HOURS = 2;
    /** Riders drove for nothing this many times; the client can order again. */
    static final int MAX_MISSED_PAYMENTS = 2;

    private final MerchantOrderRepository merchantRepo;
    private final SystemSettingsService settings;
    private final RiderDispatchNotifier dispatch;
    private final NotificationService notifications;
    private final MerchantOrderService merchantOrders;
    private final CurrentUser currentUser;
    private final com.wegotcha.backend.repository.UserRepository userRepo;
    private final BusinessStaffService staff;

    /** PENDING_MERCHANT past the store's deadline -> EXPIRED; tells the client and the store. */
    @Transactional
    public int expireMerchantSilent() {
        int n = 0;
        for (MerchantOrder o : merchantRepo.findMerchantSilentForUpdate(ManilaTime.now())) {
            OrderTransitions.require(OrderTransitions.MERCHANT, o.getStatus(), MerchantOrderStatus.EXPIRED);
            o.setStatus(MerchantOrderStatus.EXPIRED);
            o.setStatusChangedAt(ManilaTime.now());
            merchantRepo.save(o);
            String name = o.getMerchant().getName() == null || o.getMerchant().getName().isBlank() ? "The store" : o.getMerchant().getName();
            notifications.notify(o.getClient(), null, NotificationType.ORDER, "Order expired",
                    name + " didn't respond in time, so your order expired.", "/orders/" + o.getId(), "order-expired:" + o.getId());
            tellStore(o, "Order expired",
                    "Order #" + o.getId() + " expired because you didn't respond in time.", "order-expired-store:" + o.getId());
            n++;
        }
        return n;
    }

    /** SEARCHING_RIDER past the search window -> EXPIRED; tells the client. */
    @Transactional
    public int expireNoRider() {
        var cutoff = ManilaTime.now().minusMinutes(settings.getOrCreate().getRiderSearchMinutes());
        int n = 0;
        for (MerchantOrder o : merchantRepo.findNoRiderForUpdate(cutoff)) {
            if (o.getResumeStatus() != null) { // cooked and maybe paid: it cannot just expire
                merchantOrders.cancelNoRider(o);
                n++;
                continue;
            }
            OrderTransitions.require(OrderTransitions.MERCHANT, o.getStatus(), MerchantOrderStatus.EXPIRED);
            o.setStatus(MerchantOrderStatus.EXPIRED);
            o.setStatusChangedAt(ManilaTime.now());
            merchantRepo.save(o);
            noRider(o.getClient(), "/orders/" + o.getId(), "order-expired:" + o.getId());
            tellStore(o, "Order expired",
                    "Order #" + o.getId() + " expired: no rider was found in time.", "order-expired:" + o.getId());
            n++;
        }
        return n;
    }

    private void noRider(User client, String link, String key) {
        notifications.notify(client, null, NotificationType.ORDER, "Order expired",
                "We couldn't find a rider in time, so your order expired.", link, key);
    }

    /** Rider accepted but the client never paid in the window: back to search, rider cleared, riders pushed again. */
    @Transactional
    public int releaseUnpaid() {
        var now = ManilaTime.now();
        int n = 0;
        for (MerchantOrder o : merchantRepo.findUnpaidPastDeadlineForUpdate(now)) {
            PartnerRider rider = o.getRider();
            o.setMissedPayments((o.getMissedPayments() == null ? 0 : o.getMissedPayments()) + 1);
            if (o.getMissedPayments() >= MAX_MISSED_PAYMENTS) {
                cancelUnpaid(o, now);
                n++;
                continue;
            }
            RiderOrderReleaserImpl.returnToSearch(o);
            dispatch.dispatch(merchantRepo.save(o));
            released(o, rider, "order-released:merchant:" + o.getId() + ":" + o.getStatusChangedAt());
            n++;
        }
        return n;
    }

    private void cancelUnpaid(MerchantOrder o, java.time.LocalDateTime now) {
        OrderTransitions.require(OrderTransitions.MERCHANT, o.getStatus(), MerchantOrderStatus.CANCELLED);
        o.setStatus(MerchantOrderStatus.CANCELLED);
        o.setStatusChangedAt(now);
        if (o.getNotReceivedCount() != null && o.getNotReceivedCount() > 0) { // the client did send proof once, so an admin has to look
            o.setFlaggedAt(now);
            o.setFlagReason("PAYMENT_DISPUTE");
        }
        merchantRepo.save(o);
        String key = "order-cancelled:" + o.getId();
        String body = "Order #" + o.getId() + " was cancelled because it was not paid in time twice.";
        notifications.notify(o.getClient(), null, NotificationType.ORDER, "Order cancelled", body, "/orders/" + o.getId(), key);
        tellStore(o, "Order cancelled", body, key);
        if (o.getRider() != null) notifications.notify(o.getRider().getUser(), null, NotificationType.ORDER, "Order cancelled", body, "/rider", key);
    }

    /** No rider after the exclusive head start: push the wider ring once. */
    @Transactional
    public int widenRing() {
        var now = ManilaTime.now();
        SystemSettings s = settings.getOrCreate();
        var cutoff = now.minusMinutes(s.getRiderDispatchExclusiveMinutes());
        int n = 0;
        for (MerchantOrder o : merchantRepo.findRingDueForUpdate(cutoff)) {
            dispatch.dispatchRing(o, s.getRiderDispatchRadiusKm());
            o.setRingWidenedAt(now);
            merchantRepo.save(o);
            n++;
        }
        return n;
    }

    /** Client says they paid, the rider hasn't confirmed or reported "not received": flag for admin. Never auto-confirms. */
    @Transactional
    public int flagUnconfirmed() {
        var now = sweepTime();
        var cutoff = now.minusMinutes(settings.getOrCreate().getRiderConfirmMinutes());
        int n = merchantRepo.flagUnconfirmed(cutoff, now, RIDER_NOT_CONFIRMING);
        if (n > 0) tellAdmins(RIDER_NOT_CONFIRMING, now, "Payment not confirmed", "the client says they paid, but the store has not confirmed it.", "order-unconfirmed:");
        return n;
    }

    /** Paid (or COD) and in flight with no status change for too long. */
    @Transactional
    public int flagStale() {
        var now = sweepTime();
        var cutoff = now.minusHours(settings.getOrCreate().getRiderStaleHours());
        int n = merchantRepo.flagStale(cutoff, now, RIDER_STALE);
        if (n > 0) tellAdmins(RIDER_STALE, now, "Order is stuck", "nothing has happened for a long time.", "order-stale:");
        return n;
    }

    /** The database keeps microseconds, so the flagged rows can be found again by this exact time. */
    private static java.time.LocalDateTime sweepTime() {
        return ManilaTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }

    private void tellAdmins(String reason, java.time.LocalDateTime flaggedAt, String title, String what, String key) {
        var admins = userRepo.findByRole(Role.ADMIN);
        for (MerchantOrder o : merchantRepo.findByFlagReasonAndFlaggedAt(reason, flaggedAt)) {
            for (User admin : admins) {
                notifications.notify(admin, null, NotificationType.ORDER, title, "Order #" + o.getId() + ": " + what,
                        "/admin?tab=orders&show=check", key + o.getId() + ":" + admin.getId());
            }
        }
    }

    /**
     * Store kept the client's money but did not hand the rider the delivery fee. One reminder to the store,
     * then the order joins the admin queue. Never blocks the delivery.
     */
    @Transactional
    public int flagUnpaidRiderFees() {
        var now = ManilaTime.now();
        var cutoff = now.minusHours(RIDER_FEE_GRACE_HOURS);
        int n = 0;
        for (MerchantOrder o : merchantRepo.findRiderFeeDueForUpdate(cutoff)) {
            if (MerchantOrderService.disputed(o)) continue; // admin already has it
            o.setRiderFeeUnpaidFlaggedAt(now);
            o.setFlaggedAt(now);
            o.setFlagReason(RIDER_FEE_UNPAID);
            merchantRepo.save(o);
            String key = "order-fee-owed:" + o.getId();
            tellStore(o,
                    "Hand the delivery fee to the rider",
                    "Order #" + o.getId() + " is waiting for its delivery fee. The rider needs the cash at pickup.", key);
            for (User admin : userRepo.findByRole(Role.ADMIN)) {
                notifications.notify(admin, null, NotificationType.ORDER, "Delivery fee not handed over",
                        "Order #" + o.getId() + ": the store has not paid the rider's delivery fee.",
                        "/admin", key + ":" + admin.getId());
            }
            n++;
        }
        return n;
    }

    @Transactional(readOnly = true)
    public FlaggedRiderOrdersDTO flagged() {
        User admin = currentUser.get();
        return new FlaggedRiderOrdersDTO(
                merchantRepo.findTop100ByFlaggedAtIsNotNullOrderByFlaggedAtDesc().stream().map(o -> merchantOrders.toDto(o, admin)).toList());
    }

    private void released(MerchantOrder o, PartnerRider rider, String key) {
        notifications.notify(o.getClient(), null, NotificationType.ORDER, "Finding a new rider",
                "Your payment window passed, so we're finding another rider.", "/orders/" + o.getId(), key + ":client");
        tellStore(o, "Finding a new rider",
                "The customer didn't pay in time for order #" + o.getId() + ", so we're finding another rider.", key + ":store");
        if (rider != null) {
            notifications.notify(rider.getUser(), null, NotificationType.ORDER, "Order released",
                    "The customer didn't pay in time, so the order went back to the pool.", "/rider", key + ":rider");
        }
    }

    private void tellStore(MerchantOrder o, String title, String body, String key) {
        notifications.notify(o.getMerchant().getOwner(), null, NotificationType.ORDER, title, body, "/merchant-orders", key);
        staff.alertStaff(BusinessKind.MERCHANT, o.getMerchant().getId(), null, NotificationType.ORDER, title, body, key);
    }
}
