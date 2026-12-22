package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Repository calls are mocked, so the SQL boundaries (inclusive "<=" on the cutoff) are covered by asserting the exact
 * cutoff each rule hands to its status-guarded query: now - configured window, never anything younger.
 */
class RiderOrderTimeoutServiceTest {
    private final MerchantOrderRepository merchantRepo = mock(MerchantOrderRepository.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final RiderDispatchNotifier dispatch = mock(RiderDispatchNotifier.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final MerchantOrderService merchantOrders = mock(MerchantOrderService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final com.wegotcha.backend.repository.UserRepository userRepo =
        mock(com.wegotcha.backend.repository.UserRepository.class);
    private final RiderOrderTimeoutService service = new RiderOrderTimeoutService(merchantRepo, settings,
        dispatch, notifications, merchantOrders, currentUser, userRepo);

    private final User client = User.builder().id(9L).build();
    private final PartnerRider rider = PartnerRider.builder().id(3L).user(User.builder().id(31L).build()).build();
    private final Merchant merchant = Merchant.builder().id(1L).owner(User.builder().id(5L).build()).build();

    @BeforeEach
    void setUp() {
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        when(merchantRepo.save(any(MerchantOrder.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static void assertNear(LocalDateTime expected, LocalDateTime actual) {
        assertTrue(Duration.between(expected, actual).abs().toSeconds() < 5, expected + " vs " + actual);
    }

    private String linkOf(User to) {
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(notifications).notify(eq(to), any(), eq(NotificationType.ORDER), any(), any(), link.capture(), any());
        return link.getValue();
    }

    @Test
    void expireMerchantSilentExpiresAndNotifiesClientAndStoreOnce() {
        MerchantOrder m = MerchantOrder.builder().id(50L).merchant(merchant).client(client)
            .status(MerchantOrderStatus.PENDING_MERCHANT).merchantDeadline(ManilaTime.now().minusSeconds(1)).build();
        when(merchantRepo.findMerchantSilentForUpdate(any()))
            .thenAnswer(i -> m.getStatus() == MerchantOrderStatus.PENDING_MERCHANT ? List.of(m) : List.of());
        assertEquals(1, service.expireMerchantSilent());
        assertEquals(0, service.expireMerchantSilent());
        assertEquals(MerchantOrderStatus.EXPIRED, m.getStatus());
        assertNotNull(m.getStatusChangedAt());
        assertEquals("/orders/50", linkOf(client));
        assertEquals("/merchant-orders", linkOf(merchant.getOwner()));
        verify(notifications, times(2)).notify(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void expireNoRiderExpiresWithRightLinkAndCutoff() {
        MerchantOrder m = MerchantOrder.builder().id(50L).merchant(merchant).client(client)
            .status(MerchantOrderStatus.SEARCHING_RIDER).build();
        when(merchantRepo.findNoRiderForUpdate(any()))
            .thenAnswer(i -> m.getStatus() == MerchantOrderStatus.SEARCHING_RIDER ? List.of(m) : List.of());
        assertEquals(1, service.expireNoRider());
        assertEquals(0, service.expireNoRider());
        assertEquals(MerchantOrderStatus.EXPIRED, m.getStatus());
        assertEquals("/orders/50", linkOf(client));
        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(merchantRepo, times(2)).findNoRiderForUpdate(cutoff.capture());
        assertNear(ManilaTime.now().minusMinutes(20), cutoff.getValue());
    }

    @Test
    void flagStaleGuardAllowsOverwritingEarlierNotConfirmingFlag() throws Exception {
        for (Class<?> repo : List.of(MerchantOrderRepository.class)) {
            String q = repo.getMethod("flagStale", LocalDateTime.class, LocalDateTime.class, String.class)
                .getAnnotation(org.springframework.data.jpa.repository.Query.class).value();
            assertTrue(q.contains("(o.flagReason IS NULL OR o.flagReason <> :reason)"), q);
            assertFalse(q.contains("flaggedAt IS NULL"), q);
        }
    }

    @Test
    void failingRuleDoesNotStopTheNextOne() {
        RiderOrderTimeoutService rules = mock(RiderOrderTimeoutService.class);
        when(rules.expireMerchantSilent()).thenThrow(new IllegalStateException("boom"));
        new RiderOrderSweeper(rules).sweep();
        verify(rules).releaseUnpaid();
        verify(rules).expireNoRider();
        verify(rules).widenRing();
        verify(rules).flagUnconfirmed();
        verify(rules).flagStale();
    }

    @Test
    void flagUnconfirmedUsesConfirmWindowAndReason() {
        service.flagUnconfirmed();
        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> now = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(merchantRepo).flagUnconfirmed(cutoff.capture(), now.capture(), eq("RIDER_NOT_CONFIRMING"));
        assertEquals(now.getValue().minusMinutes(15), cutoff.getValue());
    }

    @Test
    void flagStaleUsesStaleHoursAndReason() {
        service.flagStale();
        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> now = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(merchantRepo).flagStale(cutoff.capture(), now.capture(), eq("RIDER_STALE"));
        assertEquals(now.getValue().minusHours(3), cutoff.getValue());
    }

    @Test
    void releaseUnpaidResetsOrderRepushesRidersAndIsIdempotent() {
        MerchantOrder m = MerchantOrder.builder().id(50L).merchant(merchant).client(client).rider(rider)
            .status(MerchantOrderStatus.PENDING_PAYMENT).paymentDeadline(ManilaTime.now().minusSeconds(1)).build();
        // Stand-in for the locked query: once released an order no longer matches.
        when(merchantRepo.findUnpaidPastDeadlineForUpdate(any()))
            .thenAnswer(i -> m.getStatus() == MerchantOrderStatus.PENDING_PAYMENT ? List.of(m) : List.of());

        assertEquals(1, service.releaseUnpaid());
        assertEquals(0, service.releaseUnpaid());

        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, m.getStatus());
        assertNull(m.getRider());
        assertNull(m.getPaymentDeadline());
        assertNotNull(m.getSearchStartedAt());
        assertNull(m.getRingWidenedAt());
        verify(dispatch, times(1)).dispatch(m);
        verify(notifications, times(3)).notify(any(), any(), eq(NotificationType.ORDER), any(), any(), any(), any());
        assertEquals("/orders/50", linkOf(client));
    }

    @Test
    void widenRingPushesOnceAndMarksTheOrder() {
        MerchantOrder m = MerchantOrder.builder().id(50L).merchant(merchant).client(client)
            .status(MerchantOrderStatus.SEARCHING_RIDER).searchStartedAt(ManilaTime.now().minusMinutes(3)).build();
        when(merchantRepo.findRingDueForUpdate(any())).thenAnswer(i -> m.getRingWidenedAt() == null ? List.of(m) : List.of());

        assertEquals(1, service.widenRing());
        assertEquals(0, service.widenRing());

        assertNotNull(m.getRingWidenedAt());
        verify(dispatch, times(1)).dispatchRing(m, 5.0);
        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(merchantRepo, times(2)).findRingDueForUpdate(cutoff.capture());
        assertNear(ManilaTime.now().minusMinutes(2), cutoff.getValue());
    }

    @Test
    void sweepWithNothingDueTouchesNothingAndNeverConfirmsPayment() {
        var sweeper = new RiderOrderSweeper(service);
        sweeper.sweep();
        sweeper.sweep();
        verify(merchantRepo, never()).save(any());
        verifyNoInteractions(dispatch, notifications);
        verify(merchantRepo, times(2)).flagStale(any(), any(), eq("RIDER_STALE"));
    }

    @Test
    void unansweredDeliveriesAreConfirmedAfterADayButDisputedOnesAreLeftForAdmin() {
        MerchantOrder quiet = MerchantOrder.builder().id(60L).build();
        MerchantOrder disputed = MerchantOrder.builder().id(61L).flagReason("CLIENT_NOT_RECEIVED").build();
        org.mockito.ArgumentCaptor<LocalDateTime> cutoff = org.mockito.ArgumentCaptor.forClass(LocalDateTime.class);
        when(merchantRepo.findByStatusAndRiderDeliveredAtBefore(eq(MerchantOrderStatus.PICKED_UP), cutoff.capture()))
            .thenReturn(List.of(quiet, disputed));

        assertEquals(1, service.autoConfirmDelivered());

        assertNear(ManilaTime.now().minusHours(24), cutoff.getValue());
        verify(merchantOrders).autoConfirm(quiet);
        verify(merchantOrders, never()).autoConfirm(disputed);
    }
}
