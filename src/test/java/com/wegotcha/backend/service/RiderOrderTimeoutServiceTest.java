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
import static org.mockito.ArgumentMatchers.contains;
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
        dispatch, notifications, merchantOrders, currentUser, userRepo, com.wegotcha.backend.support.TestStaff.none());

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
            assertTrue(q.contains("(o.flagReason IS NULL OR o.flagReason NOT IN (:reason,"), q);
            assertFalse(q.contains("flaggedAt IS NULL"), q);
        }
    }

    @Test
    void failingRuleDoesNotStopTheNextOne() {
        RiderOrderTimeoutService rules = mock(RiderOrderTimeoutService.class);
        when(rules.expireMerchantSilent()).thenThrow(new IllegalStateException("boom"));
        new RiderOrderSweeper(rules, mock(com.wegotcha.backend.repository.MerchantOrderRepository.class)).sweep();
        verify(rules).cancelUnpaid();
        verify(rules).remindUnpaid();
        verify(rules).expireNoRider();
        verify(rules).closeRiderJobs();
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
    void adminsAreToldAboutOrdersThatWereJustFlagged() {
        User admin = User.builder().id(1L).role(Role.ADMIN).build();
        when(userRepo.findByRole(Role.ADMIN)).thenReturn(List.of(admin));
        for (String reason : List.of("RIDER_NOT_CONFIRMING", "RIDER_STALE")) {
            when(merchantRepo.findByFlagReasonAndFlaggedAt(eq(reason), any())).thenReturn(List.of(MerchantOrder.builder().id(50L).build()));
        }
        when(merchantRepo.flagUnconfirmed(any(), any(), any())).thenReturn(1);
        when(merchantRepo.flagStale(any(), any(), any())).thenReturn(1);
        assertEquals(1, service.flagUnconfirmed());
        assertEquals(1, service.flagStale());
        verify(notifications).notify(eq(admin), any(), eq(NotificationType.ORDER), eq("Payment not confirmed"), contains("#50"), eq("/admin?tab=orders&show=check"), eq("order-unconfirmed:50:1"));
        verify(notifications).notify(eq(admin), any(), eq(NotificationType.ORDER), eq("Order is stuck"), contains("#50"), eq("/admin?tab=orders&show=check"), eq("order-stale:50:1"));
    }

    @Test
    void nothingFlaggedTellsNobody() {
        service.flagUnconfirmed();
        service.flagStale();
        verifyNoInteractions(notifications);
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
    void anUnpaidOrderIsCancelledTheFirstTimeAndNoNewRiderIsCalled() {
        MerchantOrder m = unpaid(ManilaTime.now().minusSeconds(1));
        // Stand-in for the locked query: once cancelled an order no longer matches.
        when(merchantRepo.findUnpaidPastDeadlineForUpdate(any()))
            .thenAnswer(i -> m.getStatus() == MerchantOrderStatus.PENDING_PAYMENT ? List.of(m) : List.of());

        assertEquals(1, service.cancelUnpaid());
        assertEquals(0, service.cancelUnpaid());

        assertEquals(MerchantOrderStatus.CANCELLED, m.getStatus());
        assertEquals("The order was not paid in time.", m.getDeclineReason());
        assertNull(m.getPaymentDeadline());
        assertNull(m.getFlagReason());
        verifyNoInteractions(dispatch);
        verify(notifications, times(3)).notify(any(), any(), eq(NotificationType.ORDER), eq("Order cancelled"), any(), any(), any());
        assertEquals("/orders/50", linkOf(client));
        assertEquals("/rider", linkOf(rider.getUser()));
    }

    @Test
    void adminChecksAnUnpaidOrderWhenTheStoreRefusedAnEarlierProof() {
        MerchantOrder m = unpaid(ManilaTime.now().minusSeconds(1));
        m.setNotReceivedCount(1);
        when(merchantRepo.findUnpaidPastDeadlineForUpdate(any())).thenReturn(List.of(m));
        User admin = User.builder().id(99L).build();
        when(userRepo.findByRole(Role.ADMIN)).thenReturn(List.of(admin));
        service.cancelUnpaid();
        assertEquals("PAYMENT_DISPUTE", m.getFlagReason());
        assertNotNull(m.getFlaggedAt());
        assertEquals("The payment couldn't be verified.", m.getDeclineReason());
        // Nobody may be told "did not pay": the client says they did.
        verify(notifications).notify(eq(admin), any(), any(), eq("Payment problem"), contains("did not receive it"), any(), eq("order-payment-dispute:50"));
        verify(notifications).notify(eq(client), any(), any(), eq("Order cancelled"), contains("Admin was notified"), any(), any());
        verify(notifications, never()).notify(any(), any(), any(), any(), contains("not pay in time"), any(), any());
        verify(notifications, never()).notify(any(), any(), any(), any(), contains("not paid in time"), any(), any());
    }

    @Test
    void theClientIsRemindedFiveMinutesBeforeTheOrderIsCancelled() {
        MerchantOrder m = unpaid(ManilaTime.now().plusMinutes(5).minusSeconds(20));
        when(merchantRepo.findUnpaidDueBetween(any(), any())).thenReturn(List.of(m));
        assertEquals(1, service.remindUnpaid());
        ArgumentCaptor<LocalDateTime> until = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(merchantRepo).findUnpaidDueBetween(any(), until.capture());
        assertNear(ManilaTime.now().plusMinutes(5), until.getValue());
        // One alert per payment window: the key holds the deadline, and a repeated key is dropped.
        verify(notifications).notify(eq(client), any(), eq(NotificationType.ORDER), eq("Pay now to keep your order"),
            contains("5 min left"), eq("/orders/50"), eq("order-pay-soon:50:" + m.getPaymentDeadline()));
        verifyNoMoreInteractions(notifications);
    }

    @Test
    void aClientWhoseProofWasRefusedIsNotToldToPayAgain() {
        MerchantOrder m = unpaid(ManilaTime.now().plusMinutes(4));
        m.setNotReceivedCount(1);
        when(merchantRepo.findUnpaidDueBetween(any(), any())).thenReturn(List.of(m));
        service.remindUnpaid();
        verify(notifications).notify(eq(client), any(), any(), eq("Send your proof again"), contains("Check the reference"), any(), any());
        verifyNoMoreInteractions(notifications);
    }

    @Test
    void noReminderWhenTheWholeWindowIsFiveMinutesOrLess() {
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().paymentWindowMinutes(5).build());
        assertEquals(0, service.remindUnpaid());
        verifyNoInteractions(merchantRepo, notifications);
    }

    private MerchantOrder unpaid(LocalDateTime deadline) {
        return MerchantOrder.builder().id(50L).merchant(merchant).client(client).rider(rider)
            .status(MerchantOrderStatus.PENDING_PAYMENT).paymentDeadline(deadline).build();
    }

    @Test
    void aPaidOrderNoNewRiderTookIsNotSilentlyExpired() {
        MerchantOrder m = MerchantOrder.builder().id(50L).merchant(merchant).client(client)
            .status(MerchantOrderStatus.SEARCHING_RIDER).resumeStatus(MerchantOrderStatus.PREPARING).build();
        when(merchantRepo.findNoRiderForUpdate(any())).thenReturn(List.of(m));
        assertEquals(1, service.expireNoRider());
        verify(merchantOrders).cancelNoRider(m);
        assertNotEquals(MerchantOrderStatus.EXPIRED, m.getStatus());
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
        var sweeper = new RiderOrderSweeper(service, mock(com.wegotcha.backend.repository.MerchantOrderRepository.class));
        sweeper.sweep();
        sweeper.sweep();
        verify(merchantRepo, never()).save(any());
        verifyNoInteractions(dispatch);
        verify(notifications, never()).notify(any(), any(), any(), any(), any(), any(), any());
        verify(merchantRepo, times(2)).flagStale(any(), any(), eq("RIDER_STALE"));
    }
}
