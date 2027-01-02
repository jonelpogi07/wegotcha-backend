package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.MerchantOrderDTO;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** A paid or cash order that cannot be finished: hand back, store cancels, admin closes, client not at the door. */
class OrderReturnTest {
    private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final PartnerRiderService riders = mock(PartnerRiderService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final RiderDispatchNotifier dispatch = mock(RiderDispatchNotifier.class);
    private final GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final MerchantOrderService service = new MerchantOrderService(orders, mock(MerchantRepository.class), currentUser,
        settings, mock(DeliveryFeeCalculator.class), riders, mock(CodPolicy.class), ledger, users, mock(BlockService.class),
        notifications, mock(LowBalanceNotifier.class), dispatch, mock(ReviewRepository.class),
        com.wegotcha.backend.support.TestStaff.none(), mock(MerchantProductRepository.class), mock(OpenFees.class), new com.wegotcha.backend.service.RiderDropRules(org.mockito.Mockito.mock(com.wegotcha.backend.repository.RiderDropRepository.class)));
    private final RiderOrderReleaserImpl tracker = new RiderOrderReleaserImpl(orders, dispatch, notifications,
        com.wegotcha.backend.support.TestStaff.none());

    private final User owner = User.builder().id(5L).role(Role.USER).build();
    private final User client = User.builder().id(9L).role(Role.USER).firstName("Cy").build();
    private final User riderUser = User.builder().id(31L).role(Role.USER).firstName("Rey").idVerifiedAt(ManilaTime.now()).build();
    private final User admin = User.builder().id(1L).role(Role.ADMIN).build();
    private final PartnerRider rider = PartnerRider.builder().id(3L).user(riderUser).build();
    private final Merchant store = Merchant.builder().id(1L).owner(owner).name("Ana Store").lat(15.30).lng(120.55).build();
    private final MerchantOrder order = MerchantOrder.builder().id(50L).merchant(store).client(client).rider(rider)
        .itemSubtotal(400.0).serviceFee(40.0).feePercent(10).feeGigCoins(40).deliveryFee(39)
        .dropoffLat(15.25).dropoffLng(120.55).paymentMethod(RiderPaymentMethod.ONLINE_PAYMENT).build();

    @BeforeEach
    void setUp() {
        com.wegotcha.backend.common.UploadUrl.configure("cloudinary://k:s@c");
        when(orders.findByIdForUpdate(50L)).thenReturn(Optional.of(order));
        when(orders.findById(50L)).thenReturn(Optional.of(order));
        when(orders.save(any(MerchantOrder.class))).thenAnswer(i -> i.getArgument(0));
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        when(riders.requireActiveRider(riderUser)).thenReturn(rider);
        when(riders.requireRider(riderUser)).thenReturn(rider);
        when(users.findByRole(Role.ADMIN)).thenReturn(List.of(admin));
    }

    private void as(User u) { when(currentUser.requireNonAdmin()).thenReturn(u); when(currentUser.get()).thenReturn(u); }

    private void paid(MerchantOrderStatus st) {
        order.setStatus(st);
        order.setPaymentSubmittedAt(ManilaTime.now().minusMinutes(20));
        order.setPaymentConfirmedAt(ManilaTime.now().minusMinutes(15));
    }

    private void riderAt(double lat, LocalDateTime when) {
        rider.setLastLat(lat);
        rider.setLastLng(120.55);
        rider.setLocationUpdatedAt(when);
    }

    private static final String PHOTO = "https://res.cloudinary.com/c/closed.jpg";

    /** 0.001 degrees of latitude is about 111 m. */
    @Test
    void onlyARiderStandingAtTheStoreWithAPhotoCanSayNobodyIsThere() {
        for (MerchantOrderStatus st : List.of(MerchantOrderStatus.READY_FOR_PICKUP, MerchantOrderStatus.PICKED_UP)) {
            paid(st);
            order.setFlagReason(null);
            order.setFlaggedAt(null);
            order.setNotTherePhotoUrl(null);
            order.setReturnStartedAt(st == MerchantOrderStatus.PICKED_UP ? ManilaTime.now() : null);
            as(riderUser);
            riderAt(15.25, ManilaTime.now()); // still at the client's place
            assertEquals(409, refused(() -> service.reportNotThere(50L, PHOTO)));
            riderAt(15.302, ManilaTime.now());
            assertEquals(409, refused(() -> service.reportNotThere(50L, PHOTO)));
            riderAt(15.30, ManilaTime.now().minusMinutes(3));
            assertEquals(409, refused(() -> service.reportNotThere(50L, PHOTO)));
            riderAt(15.301, ManilaTime.now());
            assertEquals(400, refused(() -> service.reportNotThere(50L, null)));
            assertEquals(400, refused(() -> service.reportNotThere(50L, "https://example.com/closed.jpg")));
            assertNull(order.getFlaggedAt());

            assertNull(service.reportNotThere(50L, PHOTO).getNotTherePhotoUrl(), "only admin sees the photo");
            assertEquals("STORE_NOT_THERE", order.getFlagReason());
            assertEquals(PHOTO, service.toDto(order, admin).getNotTherePhotoUrl());
            service.reportNotThere(50L, null); // a second tap changes nothing
            assertEquals(PHOTO, order.getNotTherePhotoUrl());
        }
    }

    @Test
    void theRiderAddsAPhotoOfTheItemsOnlyBeforeLeavingTheStore() {
        paid(MerchantOrderStatus.READY_FOR_PICKUP);
        as(riderUser);
        assertEquals(400, refused(() -> service.pickupPhoto(50L, "https://example.com/items.jpg")));
        assertEquals(400, refused(() -> service.pickupPhoto(50L, null)));
        assertEquals(PHOTO, service.pickupPhoto(50L, PHOTO).getPickupPhotoUrl());
        for (User u : List.of(client, owner, admin)) assertEquals(PHOTO, service.toDto(order, u).getPickupPhotoUrl());
        RiderOrderReleaserImpl.returnToSearch(order);
        assertNull(order.getPickupPhotoUrl(), "the next rider takes their own");

        order.setRider(rider);
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        assertEquals(409, refused(() -> service.pickupPhoto(50L, PHOTO)));
    }

    @Test
    void theRiderAndTheStoreCanMessageEachOther() {
        paid(MerchantOrderStatus.PREPARING);
        long chat = ChatNotificationService.pickupThreadId(50L);
        for (User u : List.of(riderUser, owner)) assertEquals(chat, service.toDto(order, u).getRiderStoreChatThreadId());
        assertNull(service.toDto(order, client).getRiderStoreChatThreadId());
        order.setRider(null);
        assertNull(service.toDto(order, owner).getRiderStoreChatThreadId());
    }

    @Test
    void anEarlierReportAboutTheClientDoesNotHideAClosedStore() {
        for (String earlier : List.of("CLIENT_NOT_THERE", "CLIENT_NOT_RECEIVED")) {
            clearInvocations(notifications);
            paid(MerchantOrderStatus.PICKED_UP);
            order.setFlagReason(earlier);
            order.setFlaggedAt(ManilaTime.now().minusMinutes(30));
            order.setReturnStartedAt(ManilaTime.now());
            as(riderUser);
            riderAt(15.30, ManilaTime.now());
            assertEquals("STORE_NOT_THERE", service.reportNotThere(50L, PHOTO).getFlagReason());
            verify(notifications).notify(eq(admin), any(), any(), eq("Order problem"), contains("the store was reported"), any(), any());
        }
    }

    /** Alerts with the same key are sent once, so a store closed at pickup and again at the return needs two keys. */
    @Test
    void aStoreClosedAgainAtTheReturnTellsAdminAgain() {
        as(riderUser);
        riderAt(15.30, ManilaTime.now());
        paid(MerchantOrderStatus.READY_FOR_PICKUP);
        service.reportNotThere(50L, PHOTO);
        order.setFlagReason(null); // picking up settles it
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        order.setReturnStartedAt(ManilaTime.now());
        service.reportNotThere(50L, PHOTO);
        var keys = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(notifications, times(2)).notify(eq(admin), any(), any(), eq("Order problem"), any(), any(), keys.capture());
        assertNotEquals(keys.getAllValues().get(0), keys.getAllValues().get(1));
    }

    private static int refused(org.junit.jupiter.api.function.Executable e) {
        return assertThrows(ResponseStatusException.class, e).getStatusCode().value();
    }

    private String told(User to, String title) {
        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(notifications, atLeastOnce()).notify(eq(to), any(), any(), eq(title), body.capture(), any(), any());
        return body.getValue();
    }

    // ---- the rider hands a paid order to another rider ----

    @Test
    void aPaidOrderHandedBackGoesOnWithTheNextRiderWithoutPayingAgain() {
        paid(MerchantOrderStatus.READY_FOR_PICKUP);
        as(riderUser);
        MerchantOrderDTO dto = service.drop(50L);
        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, dto.getStatus());
        assertEquals(MerchantOrderStatus.READY_FOR_PICKUP, order.getResumeStatus());
        assertNotNull(order.getPaymentConfirmedAt());
        verify(dispatch).dispatch(order);

        var next = org.mockito.ArgumentCaptor.forClass(MerchantOrderStatus.class);
        var deadline = org.mockito.ArgumentCaptor.forClass(LocalDateTime.class);
        when(orders.claim(eq(50L), eq(rider), next.capture(), deadline.capture(), any())).thenReturn(1);
        service.accept(50L);
        assertEquals(MerchantOrderStatus.READY_FOR_PICKUP, next.getValue());
        assertNull(deadline.getValue());
    }

    @Test
    void aRiderWhoGotTheFeeOrTheFoodCannotHandTheOrderBack() {
        paid(MerchantOrderStatus.READY_FOR_PICKUP);
        order.setRiderFeePaidAt(ManilaTime.now());
        as(riderUser);
        assertEquals(409, refused(() -> service.drop(50L)));
        order.setRiderFeePaidAt(null);
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        assertEquals(409, refused(() -> service.drop(50L)));
    }

    @Test
    void aCashClientCannotCancelFoodThatIsAlreadyBeingMade() {
        order.setPaymentMethod(RiderPaymentMethod.COD);
        as(client);
        for (MerchantOrderStatus st : List.of(MerchantOrderStatus.PREPARING, MerchantOrderStatus.READY_FOR_PICKUP, MerchantOrderStatus.PICKED_UP)) {
            order.setStatus(st);
            assertEquals(409, refused(() -> service.cancelByClient(50L)));
        }
        order.setStatus(MerchantOrderStatus.SEARCHING_RIDER);
        order.setResumeStatus(MerchantOrderStatus.PREPARING);
        assertEquals(409, refused(() -> service.cancelByClient(50L)));
    }

    // ---- the store or the admin cancels ----

    @Test
    void theStoreCancelsAPaidOrderAndMustReturnTheMoney() {
        paid(MerchantOrderStatus.PREPARING);
        as(owner);
        MerchantOrderDTO dto = service.cancelByStore(50L, "No more chicken.");
        assertEquals(MerchantOrderStatus.CANCELLED, dto.getStatus());
        assertEquals("No more chicken.", dto.getDeclineReason());
        assertEquals("PAID_CANCELLED", order.getFlagReason());
        assertNotNull(order.getFlaggedAt());
        assertEquals("The store cancelled order #50: No more chicken. The store will return your ₱479.", told(client, "Order cancelled"));
        verifyNoInteractions(ledger);
    }

    @Test
    void theStoreCannotCancelAnOrderThatLeft() {
        paid(MerchantOrderStatus.PICKED_UP);
        as(owner);
        assertEquals(409, refused(() -> service.cancelByStore(50L, "x")));
    }

    @Test
    void adminClosesAnyOpenOrderButNotAFinishedOne() {
        as(admin);
        for (MerchantOrderStatus st : MerchantOrderStatus.values()) {
            order.setStatus(st);
            boolean over = List.of(MerchantOrderStatus.DELIVERED, MerchantOrderStatus.CANCELLED, MerchantOrderStatus.EXPIRED,
                MerchantOrderStatus.REJECTED_BY_MERCHANT).contains(st);
            if (over) assertEquals(409, refused(() -> service.cancelByAdmin(50L, "stuck")));
            else assertEquals(MerchantOrderStatus.CANCELLED, service.cancelByAdmin(50L, "stuck").getStatus());
        }
        as(client);
        order.setStatus(MerchantOrderStatus.PREPARING);
        assertEquals(403, refused(() -> service.cancelByAdmin(50L, "stuck")));
    }

    // ---- the client is not at the door ----

    @Test
    void theWaitStartsOnlyAtThePin() {
        paid(MerchantOrderStatus.PICKED_UP);
        as(riderUser);
        riderAt(15.26, ManilaTime.now()); // about 1.1 km away
        assertEquals(409, refused(() -> service.startWait(50L)));
        riderAt(15.2505, ManilaTime.now().minusMinutes(10)); // at the pin, but ten minutes ago
        assertEquals(409, refused(() -> service.startWait(50L)));
        riderAt(15.2505, ManilaTime.now()); // about 55 m
        MerchantOrderDTO dto = service.startWait(50L);
        assertNotNull(dto.getWaitStartedAt());
        assertEquals(dto.getWaitStartedAt().plusMinutes(15), dto.getWaitEndsAt());
        assertTrue(told(client, "Your rider is here").contains("15 minutes"));
    }

    @Test
    void returningNeedsFifteenMinutesAtThePin() {
        paid(MerchantOrderStatus.PICKED_UP);
        as(riderUser);
        assertEquals(409, refused(() -> service.startReturn(50L)));
        order.setWaitStartedAt(ManilaTime.now().minusMinutes(14));
        order.setWaitSeenAt(ManilaTime.now());
        assertEquals(409, refused(() -> service.startReturn(50L)));
        order.setWaitStartedAt(ManilaTime.now().minusMinutes(16));
        order.setWaitSeenAt(ManilaTime.now().minusMinutes(9)); // nobody knows where the rider was
        assertEquals(409, refused(() -> service.startReturn(50L)));
        order.setWaitSeenAt(ManilaTime.now());
        assertNotNull(service.startReturn(50L).getReturnStartedAt());
    }

    @Test
    void movingAwayStopsTheClockAndASilentPhoneStartsItAgain() {
        paid(MerchantOrderStatus.PICKED_UP);
        LocalDateTime started = ManilaTime.now().minusMinutes(10);
        order.setWaitStartedAt(started);
        order.setWaitSeenAt(ManilaTime.now().minusSeconds(15));
        when(orders.findWaiting(3L)).thenReturn(List.of(order));

        tracker.trackWait(3L, 15.2505, 120.55); // still there
        verify(orders).updateWait(eq(50L), eq(started), any());
        tracker.trackWait(3L, 15.252, 120.55); // about 220 m: a jump of the GPS does not count, but does not stop it
        verify(orders, times(1)).updateWait(any(), any(), any());
        tracker.trackWait(3L, 15.26, 120.55); // left
        verify(orders).updateWait(50L, null, null);
        order.setWaitSeenAt(ManilaTime.now().minusMinutes(6));
        tracker.trackWait(3L, 15.2505, 120.55); // back after a silent gap: from zero
        verify(orders).updateWait(eq(50L), org.mockito.ArgumentMatchers.argThat(t -> t != null && t.isAfter(started)), any());
    }

    @Test
    void theStoreGetsTheItemsBackAndEverybodyHearsWhoPays() {
        for (RiderPaymentMethod how : RiderPaymentMethod.values()) {
            clearInvocations(notifications);
            order.setStatus(MerchantOrderStatus.PICKED_UP);
            order.setPaymentMethod(how);
            order.setReturnStartedAt(null);
            as(owner);
            assertEquals(409, refused(() -> service.returned(50L)));
            order.setReturnStartedAt(ManilaTime.now());
            MerchantOrderDTO dto = service.returned(50L);
            assertEquals(MerchantOrderStatus.CANCELLED, dto.getStatus());
            assertNotNull(order.getReturnedAt());
            boolean cod = how == RiderPaymentMethod.COD;
            assertTrue(told(riderUser, "Order returned").contains(cod ? "₱440" : "You keep the ₱39 delivery fee"));
            assertTrue(told(client, "Order returned").contains(cod ? "Cash on delivery is off" : "not returned"));
        }
        verifyNoInteractions(ledger);
    }

    @Test
    void aRiderWhosePhoneWentQuietCanBeReported() {
        paid(MerchantOrderStatus.PICKED_UP);
        order.setWaitStartedAt(ManilaTime.now().minusMinutes(20));
        order.setWaitSeenAt(ManilaTime.now().minusMinutes(6));
        as(client);
        assertTrue(service.reportNotDelivered(50L).getWaitSilent());
        assertEquals("CLIENT_NOT_RECEIVED", order.getFlagReason());
    }

    @Test
    void theClientCanStillGetTheOrderUntilTheStoreHasItAndCannotReportItMeanwhile() {
        paid(MerchantOrderStatus.PICKED_UP);
        order.setWaitStartedAt(ManilaTime.now());
        order.setWaitSeenAt(ManilaTime.now());
        as(client);
        assertEquals(409, refused(() -> service.reportNotDelivered(50L)));
        order.setReturnStartedAt(ManilaTime.now());
        as(riderUser);
        riderAt(15.30, ManilaTime.now());
        assertEquals("STORE_NOT_THERE", service.reportNotThere(50L, PHOTO).getFlagReason());
        MerchantOrderDTO dto = service.delivered(50L);
        assertEquals(MerchantOrderStatus.DELIVERED, dto.getStatus());
        assertNull(dto.getWaitStartedAt());
        assertNull(dto.getReturnStartedAt());
    }
}
