package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.MerchantOrder;
import com.wegotcha.backend.domain.MerchantOrderStatus;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Releases a rider's pre-payment delivery orders. Kept apart from MerchantOrderService: PartnerRiderService needs this, and the service needs PartnerRiderService. */
@Component
@RequiredArgsConstructor
class RiderOrderReleaserImpl implements RiderOrderReleaser {
    private final MerchantOrderRepository orderRepo;
    private final RiderDispatchNotifier dispatch;
    private final NotificationService notifications;
    private final BusinessStaffService staff;

    @Override
    @Transactional
    public void releasePrePayment(Long riderId) {
        // The locked query only returns orders still unpaid once their row locks are held, so no re-read is needed.
        for (MerchantOrder o : orderRepo.findByRiderIdAndStatusAndPaymentSubmittedAtIsNull(
                riderId, MerchantOrderStatus.PENDING_PAYMENT)) {
            returnToSearch(o);
            dispatch.dispatch(orderRepo.save(o));
            String key = "order-released:rider:" + o.getId() + ":" + o.getStatusChangedAt();
            notifications.notify(o.getClient(), null, NotificationType.ORDER, "Finding a new rider",
                    "Your rider is no longer available, so we're finding another one.", "/orders/" + o.getId(), key);
            String left = "The rider left order #" + o.getId() + ", so we're finding another one.";
            notifications.notify(o.getMerchant().getOwner(), null, NotificationType.ORDER, "Finding a new rider", left, "/merchant-orders", key);
            staff.alertStaff(com.wegotcha.backend.domain.BusinessKind.MERCHANT, o.getMerchant().getId(), null, NotificationType.ORDER, "Finding a new rider", left, key);
        }
    }

    @Override
    @Transactional
    public boolean trackWait(Long riderId, double lat, double lng) {
        var now = ManilaTime.now();
        for (MerchantOrder o : orderRepo.findWaiting(riderId)) {
            double meters = DoorWait.metersFromPin(o, lat, lng);
            if (meters > DoorWait.LEFT_METERS) orderRepo.updateWait(o.getId(), null, null);
            else if (meters <= DoorWait.AT_PIN_METERS) orderRepo.updateWait(o.getId(), DoorWait.silent(o, now) ? now : o.getWaitStartedAt(), now);
        }
        return orderRepo.countActiveForRider(riderId) > 0;
    }

    /** Back to the dispatch pool: no rider, no payment clock, fresh search window. Cooking that started goes on with the next rider. */
    static void returnToSearch(MerchantOrder o) {
        OrderTransitions.require(OrderTransitions.MERCHANT, o.getStatus(), MerchantOrderStatus.SEARCHING_RIDER);
        var now = ManilaTime.now();
        if (o.getStatus() != MerchantOrderStatus.PENDING_PAYMENT) o.setResumeStatus(o.getStatus());
        o.setStatus(MerchantOrderStatus.SEARCHING_RIDER);
        o.setFormerRiderUserId(o.getRider().getUser().getId());
        o.setRider(null);
        o.setRiderAcceptedAt(null);
        o.setPaymentDeadline(null);
        o.setSearchStartedAt(now);
        o.setRingWidenedAt(null);
        o.setPickupPhotoUrl(null);
        o.setStatusChangedAt(now);
    }
}
