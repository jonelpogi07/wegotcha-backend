package com.wegotcha.backend.service;

import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.PartnerRiderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Pushes a new open job to every approved rider who is available and near the store: the same rule as the rider's
 * Available tab (RiderJobFeedService), so an alert always opens a list that has the job.
 * Reads the rider repository directly (not PartnerRiderService) because the rider releaser uses this and
 * PartnerRiderService depends on the releaser.
 */
@Component
@RequiredArgsConstructor
public class RiderDispatchNotifier {

    private final PartnerRiderRepository riders;
    private final NotificationService notifications;
    private final BusinessStaffService staff;
    private final SystemSettingsService settings;
    private final BlockService blocks;
    private final RiderDropRules drops;

    /** Call whenever an order enters SEARCHING_RIDER (first time or released back). */
    public void dispatch(MerchantOrder o) {
        push(o);
    }

    /** The wider ring is no longer separate: everybody was told already, and the shared event key stops a repeat. */
    public void dispatchRing(MerchantOrder o, double radiusKm) {
        push(o);
    }

    private void push(MerchantOrder o) {
        Merchant m = o.getMerchant();
        Long clientId = o.getClient().getId(), ownerId = m.getOwner().getId();
        var staffIds = staff.activeStaff(com.wegotcha.backend.domain.BusinessKind.MERCHANT, m.getId()).stream().map(u -> u.getId()).toList();
        var blocked = blocks.blockedEitherWay(clientId);
        blocked.addAll(blocks.blockedEitherWay(ownerId));
        String title = "New delivery job nearby";
        String body = (m.getName() == null ? "" : m.getName().trim())
                + (o.getDeliveryFee() == null ? "" : " · ₱" + o.getDeliveryFee() + " fee");
        var handedBackBy = drops.handedBackBy(o.getId());
        double maxKm = settings.getOrCreate().riderPickupKm();
        for (PartnerRider r : riders.findByStatusAndIsAvailableTrue(PartnerRiderStatus.APPROVED)) {
            Long uid = r.getUser().getId();
            if (Objects.equals(uid, clientId) || Objects.equals(uid, ownerId) || staffIds.contains(uid) || blocked.contains(uid)) continue;
            if (!GeoUtil.maybeWithin(maxKm, r.getLastLat(), r.getLastLng(), m.getLat(), m.getLng())) continue;
            if (!drops.mayBeOffered(uid, handedBackBy)) continue;
            // The search start is in the key so a job released back to search notifies again.
            // Both waves share the key, so the second dispatch cannot double-notify.
            notifications.notify(r.getUser(), null, NotificationType.RIDER_JOB, title, body, "/rider?order=" + o.getId(),
                    "rider-job:DELIVERY:" + o.getId() + ":" + o.getSearchStartedAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        }
    }
}
