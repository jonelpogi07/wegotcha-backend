package com.wegotcha.backend.service;

import com.wegotcha.backend.support.TestSettings;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.PartnerRiderRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RiderDispatchNotifierTest {
    private final PartnerRiderRepository riders = mock(PartnerRiderRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final BlockService blocks = mock(BlockService.class);
    private final RiderDispatchNotifier notifier = new RiderDispatchNotifier(riders, notifications, com.wegotcha.backend.support.TestStaff.none(), TestSettings.defaults(), blocks, new com.wegotcha.backend.service.RiderDropRules(org.mockito.Mockito.mock(com.wegotcha.backend.repository.RiderDropRepository.class)));

    private PartnerRider riderAt(long userId, double lat) {
        return PartnerRider.builder().id(userId).user(User.builder().id(userId).build()).lastLat(lat).lastLng(121.0).build();
    }

    @Test
    void tellsRidersNearTheStoreButNeverTheClientOrTheStore() {
        PartnerRider near = riderAt(1, 14.5), far = riderAt(2, 14.9), unknown = PartnerRider.builder().id(3L).user(User.builder().id(3L).build()).build(), client = riderAt(9, 14.5), owner = riderAt(8, 14.5);
        when(riders.findByStatusAndIsAvailableTrue(PartnerRiderStatus.APPROVED)).thenReturn(List.of(near, far, unknown, client, owner));
        Merchant m = Merchant.builder().id(1L).name("Store").lat(14.5).lng(121.0).owner(User.builder().id(8L).build()).build();
        MerchantOrder o = MerchantOrder.builder().id(60L).merchant(m).client(User.builder().id(9L).build())
            .deliveryFee(39).searchStartedAt(ManilaTime.now()).build();
        notifier.dispatch(o);
        verify(notifications).notify(eq(near.getUser()), isNull(), eq(NotificationType.RIDER_JOB), anyString(), anyString(),
            eq("/rider?order=60"), startsWith("rider-job:DELIVERY:60:"));
        // Never seen anywhere yet: told, so a new rider is not left out.
        verify(notifications).notify(eq(unknown.getUser()), isNull(), eq(NotificationType.RIDER_JOB), anyString(), anyString(),
            eq("/rider?order=60"), startsWith("rider-job:DELIVERY:60:"));
        verify(notifications, never()).notify(eq(far.getUser()), any(), any(), any(), any(), any(), any());
        verify(notifications, never()).notify(eq(client.getUser()), any(), any(), any(), any(), any(), any());
        verify(notifications, never()).notify(eq(owner.getUser()), any(), any(), any(), any(), any(), any());
        verify(notifications, times(2)).notify(any(), isNull(), eq(NotificationType.RIDER_JOB), anyString(), anyString(),
            eq("/rider?order=60"), startsWith("rider-job:DELIVERY:60:"));
    }

    /** The database keeps fewer digits of the time, so the second wave once sent the same alert again. */
    @Test
    void bothWavesShareOneKeyAfterTheOrderIsReadBack() {
        when(riders.findByStatusAndIsAvailableTrue(PartnerRiderStatus.APPROVED)).thenReturn(List.of(riderAt(1, 14.5)));
        Merchant m = Merchant.builder().id(1L).name("Store").lat(14.5).lng(121.0).owner(User.builder().id(8L).build()).build();
        MerchantOrder o = MerchantOrder.builder().id(60L).merchant(m).client(User.builder().id(9L).build()).deliveryFee(39)
            .searchStartedAt(java.time.LocalDateTime.parse("2026-12-31T14:22:27.158534205")).build();
        notifier.dispatch(o);
        o.setSearchStartedAt(java.time.LocalDateTime.parse("2026-12-31T14:22:27.158534"));
        notifier.dispatchRing(o, 15);
        verify(notifications, times(2)).notify(any(), isNull(), any(), any(), any(), any(), eq("rider-job:DELIVERY:60:2026-12-31T14:22:27"));
    }
}
