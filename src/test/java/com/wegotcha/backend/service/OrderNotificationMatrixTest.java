package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ReviewRepository;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import com.wegotcha.backend.repository.MerchantRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Who is notified on each delivery transition: everyone on the order except the actor (C=client 9, S=store owner 5, R=rider 31). */
class OrderNotificationMatrixTest {
    private final MerchantOrderRepository orderRepo = mock(MerchantOrderRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final PartnerRiderService riders = mock(PartnerRiderService.class);
    private final UserRepository userRepo = mock(UserRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final RiderDispatchNotifier dispatch = mock(RiderDispatchNotifier.class);
    private final MerchantOrderService service = new MerchantOrderService(orderRepo, mock(MerchantRepository.class), currentUser,
        settings, mock(DeliveryFeeCalculator.class), riders, mock(CodPolicy.class), mock(GigCoinLedgerService.class), userRepo,
        mock(BlockService.class), notifications, mock(LowBalanceNotifier.class), dispatch, mock(ReviewRepository.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.repository.MerchantProductRepository.class), mock(OpenFees.class), new com.wegotcha.backend.service.RiderDropRules(org.mockito.Mockito.mock(com.wegotcha.backend.repository.RiderDropRepository.class)));

    private final User owner = User.builder().id(5L).role(Role.USER).build();
    private final User client = User.builder().id(9L).role(Role.USER).build();
    private final User riderUser = User.builder().id(31L).role(Role.USER).idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();
    private final Merchant merchant = Merchant.builder().id(1L).owner(owner).name("Ana Store").build();
    private final PartnerRider rider = PartnerRider.builder().id(3L).user(riderUser).build();
    private final MerchantOrder order = MerchantOrder.builder().id(50L).merchant(merchant).client(client)
        .feeGigCoins(0).paymentMethod(RiderPaymentMethod.ONLINE_PAYMENT).build();

    private void setUp(MerchantOrderStatus st, User actor, boolean withRider) {
        order.setStatus(st);
        if (withRider) order.setRider(rider);
        when(orderRepo.findByIdForUpdate(50L)).thenReturn(Optional.of(order));
        when(orderRepo.findById(50L)).thenReturn(Optional.of(order));
        when(orderRepo.save(any(MerchantOrder.class))).thenAnswer(i -> i.getArgument(0));
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        when(currentUser.requireNonAdmin()).thenReturn(actor);
        when(currentUser.get()).thenReturn(actor);
        when(riders.requireActiveRider(riderUser)).thenReturn(rider);
        when(riders.requireRider(riderUser)).thenReturn(rider);
    }

    /** Recipients that actually receive it: NotificationService itself drops the actor, so mirror that here. */
    private String recipients(User actor) {
        ArgumentCaptor<User> to = ArgumentCaptor.forClass(User.class);
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(notifications, atLeast(0)).notify(to.capture(), any(), any(), any(), any(), any(), key.capture());
        var out = new TreeSet<String>();
        for (int i = 0; i < to.getAllValues().size(); i++) {
            User u = to.getAllValues().get(i);
            if (u.getId().equals(actor.getId())) continue;
            out.add(u.getId() == 9L ? "C" : u.getId() == 5L ? "S" : "R");
        }
        // one notification per recipient per event
        assertEquals(to.getAllValues().stream().map(User::getId).count(),
            to.getAllValues().stream().map(User::getId).distinct().count());
        return String.join("", out);
    }

    @Test void storeAcceptsNotifiesClient() {
        setUp(MerchantOrderStatus.PENDING_MERCHANT, owner, false);
        order.setMerchantDeadline(ManilaTime.now().plusMinutes(5));
        service.confirm(50L);
        assertEquals("C", recipients(owner));
    }

    @Test void storeDeclinesNotifiesClient() {
        setUp(MerchantOrderStatus.PENDING_MERCHANT, owner, false);
        service.reject(50L, "closed");
        assertEquals("C", recipients(owner));
    }

    @Test void riderAcceptsOnlineNotifiesClientAndStore() {
        setUp(MerchantOrderStatus.SEARCHING_RIDER, riderUser, false);
        when(orderRepo.claim(eq(50L), eq(rider), any(), any(), any())).thenReturn(1);
        service.accept(50L);
        assertEquals("CS", recipients(riderUser));
    }

    @Test void riderAcceptsCodNotifiesClientAndStore() {
        setUp(MerchantOrderStatus.SEARCHING_RIDER, riderUser, false);
        order.setPaymentMethod(RiderPaymentMethod.COD);
        when(orderRepo.claim(eq(50L), eq(rider), any(), any(), any())).thenReturn(1);
        service.accept(50L);
        assertEquals("CS", recipients(riderUser));
    }

    @Test void paymentSubmittedNotifiesStore() {
        setUp(MerchantOrderStatus.PENDING_PAYMENT, client, true);
        var req = new com.wegotcha.backend.dto.SubmitPaymentRequest();
        req.setReferenceNumber("REF");
        req.setProofUrl("https://res.cloudinary.com/c/image/upload/x.jpg");
        com.wegotcha.backend.common.UploadUrl.configure("cloudinary://k:s@c");
        service.submitPayment(50L, req);
        assertEquals("S", recipients(client));
    }

    @Test void paymentConfirmedNotifiesClient() {
        setUp(MerchantOrderStatus.PENDING_PAYMENT, owner, true);
        order.setPaymentSubmittedAt(ManilaTime.now());
        service.confirmPayment(50L);
        assertEquals("C", recipients(owner));
    }

    @Test void notReceivedFirstTimeNotifiesClient() {
        setUp(MerchantOrderStatus.PENDING_PAYMENT, owner, true);
        order.setPaymentSubmittedAt(ManilaTime.now());
        service.notReceived(50L);
        assertEquals("C", recipients(owner));
    }

    @Test void notReceivedSecondTimeNotifiesClient() {
        setUp(MerchantOrderStatus.PENDING_PAYMENT, owner, true);
        order.setPaymentSubmittedAt(ManilaTime.now());
        order.setNotReceivedCount(1);
        service.notReceived(50L);
        assertEquals("C", recipients(owner));
    }

    @Test void readyNotifiesRiderAndClient() {
        setUp(MerchantOrderStatus.PREPARING, owner, true);
        service.ready(50L);
        assertEquals("CR", recipients(owner));
    }

    @Test void pickedUpNotifiesClientAndStore() {
        setUp(MerchantOrderStatus.READY_FOR_PICKUP, riderUser, true);
        order.setRiderFeePaidAt(ManilaTime.now());
        service.pickedUp(50L);
        assertEquals("CS", recipients(riderUser));
    }

    @Test void deliveredNotifiesClientAndStore() {
        setUp(MerchantOrderStatus.PICKED_UP, riderUser, true);
        service.delivered(50L);
        assertEquals("CS", recipients(riderUser));
    }

    @Test void clientNotReceivedNotifiesStoreAndRider() {
        setUp(MerchantOrderStatus.PICKED_UP, client, true);
        order.setRiderDeliveredAt(ManilaTime.now());
        service.reportNotDelivered(50L);
        assertEquals("RS", recipients(client));
    }

    @Test void clientCancelWithRiderNotifiesStoreAndRider() {
        setUp(MerchantOrderStatus.PENDING_PAYMENT, client, true);
        service.cancelByClient(50L);
        assertEquals("RS", recipients(client));
    }

    @Test void clientCancelWithoutRiderNotifiesStoreOnly() {
        setUp(MerchantOrderStatus.SEARCHING_RIDER, client, false);
        service.cancelByClient(50L);
        assertEquals("S", recipients(client));
    }

    @Test void riderDropNotifiesClientAndStore() {
        setUp(MerchantOrderStatus.PENDING_PAYMENT, riderUser, true);
        service.drop(50L);
        assertEquals("CS", recipients(riderUser));
    }

    // ---- timeouts / system actor ----

    private final RiderOrderTimeoutService timeouts = new RiderOrderTimeoutService(orderRepo, settings, dispatch,
        notifications, service, currentUser, userRepo, com.wegotcha.backend.support.TestStaff.none(), org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class));

    @Test void merchantSilentExpiryNotifiesClientAndStore() {
        order.setStatus(MerchantOrderStatus.PENDING_MERCHANT);
        when(orderRepo.findMerchantSilentForUpdate(any())).thenReturn(List.of(order));
        timeouts.expireMerchantSilent();
        assertEquals("CS", recipients(User.builder().id(0L).build()));
    }

    @Test void noRiderExpiryNotifiesClientAndStore() {
        order.setStatus(MerchantOrderStatus.SEARCHING_RIDER);
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        when(orderRepo.findNoRiderForUpdate(any())).thenReturn(List.of(order));
        timeouts.expireNoRider();
        assertEquals("CS", recipients(User.builder().id(0L).build()));
    }

    @Test void unpaidCancelNotifiesClientStoreAndRider() {
        order.setStatus(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        when(orderRepo.findUnpaidPastDeadlineForUpdate(any())).thenReturn(List.of(order));
        timeouts.cancelUnpaid();
        assertEquals("CRS", recipients(User.builder().id(0L).build()));
    }

    @Test void riderDeactivationReleaseNotifiesClientAndStore() {
        order.setStatus(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        when(orderRepo.findByRiderIdAndStatusAndPaymentSubmittedAtIsNull(3L, MerchantOrderStatus.PENDING_PAYMENT))
            .thenReturn(List.of(order));
        new RiderOrderReleaserImpl(orderRepo, dispatch, notifications, com.wegotcha.backend.support.TestStaff.none()).releasePrePayment(3L);
        assertEquals("CS", recipients(User.builder().id(0L).build()));
    }
}
