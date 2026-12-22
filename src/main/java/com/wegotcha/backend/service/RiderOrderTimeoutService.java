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
    static final int CLIENT_CONFIRM_HOURS = 24;

    private final MerchantOrderRepository merchantRepo;
    private final SystemSettingsService settings;
    private final RiderDispatchNotifier dispatch;
    private final NotificationService notifications;
    private final MerchantOrderService merchantOrders;
    private final CurrentUser currentUser;
    private final com.wegotcha.backend.repository.UserRepository userRepo;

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
            notifications.notify(o.getMerchant().getOwner(), null, NotificationType.ORDER, "Order expired",
                    "Order #" + o.getId() + " expired because you didn't respond in time.", "/merchant-orders", "order-expired-store:" + o.getId());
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
            OrderTransitions.require(OrderTransitions.MERCHANT, o.getStatus(), MerchantOrderStatus.EXPIRED);
            o.setStatus(MerchantOrderStatus.EXPIRED);
            o.setStatusChangedAt(ManilaTime.now());
            merchantRepo.save(o);
            noRider(o.getClient(), "/orders/" + o.getId(), "order-expired:" + o.getId());
            notifications.notify(o.getMerchant().getOwner(), null, NotificationType.ORDER, "Order expired",
                    "Order #" + o.getId() + " expired: no rider was found in time.", "/merchant-orders", "order-expired:" + o.getId());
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
            RiderOrderReleaserImpl.returnToSearch(o);
            dispatch.dispatch(merchantRepo.save(o));
            released(o, rider, "order-released:merchant:" + o.getId() + ":" + o.getStatusChangedAt());
            n++;
        }
        return n;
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
        var now = ManilaTime.now();
        var cutoff = now.minusMinutes(settings.getOrCreate().getRiderConfirmMinutes());
        return merchantRepo.flagUnconfirmed(cutoff, now, RIDER_NOT_CONFIRMING);
    }

    /** Paid (or COD) and in flight with no status change for too long. */
    @Transactional
    public int flagStale() {
        var now = ManilaTime.now();
        var cutoff = now.minusHours(settings.getOrCreate().getRiderStaleHours());
        return merchantRepo.flagStale(cutoff, now, RIDER_STALE);
    }

    /** The client never said whether the order arrived: after a day it counts as delivered. Disputed orders wait for admin. */
    @Transactional
    public int autoConfirmDelivered() {
        int n = 0;
        for (MerchantOrder o : merchantRepo.findByStatusAndRiderDeliveredAtBefore(
                MerchantOrderStatus.PICKED_UP, ManilaTime.now().minusHours(CLIENT_CONFIRM_HOURS))) {
            if (MerchantOrderService.CLIENT_NOT_RECEIVED.equals(o.getFlagReason())) continue;
            merchantOrders.autoConfirm(o);
            n++;
        }
        return n;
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
            o.setRiderFeeUnpaidFlaggedAt(now);
            o.setFlaggedAt(now);
            o.setFlagReason(RIDER_FEE_UNPAID);
            merchantRepo.save(o);
            String key = "order-fee-owed:" + o.getId();
            notifications.notify(o.getMerchant().getOwner(), null, NotificationType.ORDER,
                    "Hand the delivery fee to the rider",
                    "Order #" + o.getId() + " is waiting for its delivery fee. The rider needs the cash at pickup.",
                    "/merchant-orders", key);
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
        notifications.notify(o.getMerchant().getOwner(), null, NotificationType.ORDER, "Finding a new rider",
                "The customer didn't pay in time for order #" + o.getId() + ", so we're finding another rider.", "/merchant-orders", key + ":store");
        if (rider != null) {
            notifications.notify(rider.getUser(), null, NotificationType.ORDER, "Order released",
                    "The customer didn't pay in time, so the order went back to the pool.", "/rider", key + ":rider");
        }
    }
}
