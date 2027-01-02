package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.ReviewRepository;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import com.wegotcha.backend.repository.MerchantRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MerchantOrderServiceTest {
    private final MerchantOrderRepository orderRepo = mock(MerchantOrderRepository.class);
    private final MerchantRepository merchantRepo = mock(MerchantRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final DeliveryFeeCalculator calculator = mock(DeliveryFeeCalculator.class);
    private final PartnerRiderService riders = mock(PartnerRiderService.class);
    private final CodPolicy codPolicy = mock(CodPolicy.class);
    private final GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
    private final UserRepository userRepo = mock(UserRepository.class);
    private final BlockService blocks = mock(BlockService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final RiderDispatchNotifier dispatch = mock(RiderDispatchNotifier.class);
    private final LowBalanceNotifier lowBalance = mock(LowBalanceNotifier.class);
    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final OpenFees openFees = mock(OpenFees.class);
    private final MerchantOrderService service = new MerchantOrderService(orderRepo, merchantRepo, currentUser,
        settings, calculator, riders, codPolicy, ledger, userRepo, blocks, notifications, lowBalance, dispatch, reviews, com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.repository.MerchantProductRepository.class), openFees, new com.wegotcha.backend.service.RiderDropRules(org.mockito.Mockito.mock(com.wegotcha.backend.repository.RiderDropRepository.class)));

    private final User owner = User.builder().id(5L).role(Role.USER)
        .gcashAccountName("Ana Store").gcashNumber("0918").gcashQrUrl("https://res.cloudinary.com/c/qr.jpg").build();
    private final User client = User.builder().id(9L).role(Role.USER).firstName("Cy").lastName("Client").phone("09170000009").build();
    private final User stranger = User.builder().id(77L).role(Role.USER).build();
    private final Merchant merchant = Merchant.builder().id(1L).owner(owner).name("Ana Store")
        .openTime(java.time.LocalTime.MIDNIGHT).closeTime(java.time.LocalTime.of(23, 59)).build();
    private final User riderUser = User.builder().id(31L).role(Role.USER).firstName("Rey").idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();
    private final PartnerRider rider = PartnerRider.builder().id(3L).user(riderUser).vehicleType(RiderVehicleType.MOTORCYCLE)
        .plateNumber("ABC123").build();
    private final PartnerRider otherRider = PartnerRider.builder().id(4L).user(User.builder().id(32L).build()).build();
    private final MerchantOrder order = MerchantOrder.builder().id(50L).merchant(merchant).client(client)
        .itemSubtotal(455.5).feePercent(10).feeGigCoins(46).deliveryFee(39).distanceKm(1.2)
        .distanceEstimated(true).paymentMethod(RiderPaymentMethod.COD).build();

    @Test
    void riderRatedOnlyForTheClientWhoReviewedADeliveredOrder() {
        order.setStatus(MerchantOrderStatus.DELIVERED);
        when(reviews.existsByReviewerIdAndWorkTypeAndWorkId(9L, Review.WorkType.MERCHANT_DELIVERY, 50L)).thenReturn(true);
        assertTrue(service.toDto(order, client).getRiderRated());
        assertFalse(service.toDto(order, owner).getRiderRated());
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        assertFalse(service.toDto(order, client).getRiderRated());
    }

    @Test
    void legacyOrderWithoutASavedServiceFeeKeepsTheOldTotal() {
        MerchantOrderDTO dto = service.toDto(order, client);
        assertEquals(0.0, dto.getServiceFee());
        assertEquals(455.5 + 39, dto.getTotalPayable());
    }

    @Test
    void newOrderStartsPendingMerchantWithNoReports() {
        assertEquals(MerchantOrderStatus.PENDING_MERCHANT, order.getStatus());
        assertEquals(0, order.getNotReceivedCount());
    }

    @Test
    void clientAndMerchantOwnerCanReadAndStrangerGets404() {
        when(orderRepo.findById(50L)).thenReturn(Optional.of(order));
        for (User ok : List.of(client, owner)) {
            when(currentUser.get()).thenReturn(ok);
            MerchantOrderDTO dto = service.get(50L);
            assertEquals(39, dto.getDeliveryFee());
            assertEquals(RiderPaymentMethod.COD, dto.getPaymentMethod());
            assertTrue(dto.getDistanceEstimated());
            assertEquals("Cy Client", dto.getClientName());
        }
        when(currentUser.get()).thenReturn(stranger);
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.get(50L)).getStatusCode().value());
    }

    @Test
    void merchantOwnerSeesTheClientsPaymentProofToCheckItsGcash() {
        order.setReferenceNumber("REF123");
        order.setProofUrl("proof");
        assertEquals("REF123", service.toDto(order, client).getReferenceNumber());
        MerchantOrderDTO forOwner = service.toDto(order, owner);
        assertEquals("REF123", forOwner.getReferenceNumber());
        assertEquals("proof", forOwner.getProofUrl());
    }

    private void actAsAdmin() {
        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        when(orderRepo.findByIdForUpdate(50L)).thenReturn(Optional.of(order));
        when(orderRepo.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void checkingAFinishedOrderClearsTheFlagAndKeepsTheReason() {
        actAsAdmin();
        for (MerchantOrderStatus done : List.of(MerchantOrderStatus.DELIVERED, MerchantOrderStatus.CANCELLED,
                MerchantOrderStatus.EXPIRED, MerchantOrderStatus.REJECTED_BY_MERCHANT)) {
            order.setStatus(done);
            order.setFlaggedAt(com.wegotcha.backend.common.ManilaTime.now());
            order.setFlagReason("PAYMENT_DISPUTE");
            MerchantOrderDTO dto = service.markChecked(50L);
            assertNull(dto.getFlaggedAt());
            assertEquals("PAYMENT_DISPUTE", dto.getFlagReason());
        }
    }

    @Test
    void aStuckOpenOrderCanBeMarkedCheckedSoToDoCanEmpty() {
        for (String reason : List.of("RIDER_STALE", "RIDER_NOT_CONFIRMING", "RIDER_FEE_UNPAID")) {
            actAsAdmin();
            order.setStatus(MerchantOrderStatus.PREPARING);
            order.setFlaggedAt(com.wegotcha.backend.common.ManilaTime.now());
            order.setFlagReason(reason);
            assertNull(service.markChecked(50L).getFlaggedAt());
            assertEquals(MerchantOrderStatus.PREPARING, order.getStatus());
        }
    }

    @Test
    void payingTheDeliveryFeeClearsItsFlag() {
        for (boolean byAdmin : new boolean[] {true, false}) {
            stored(MerchantOrderStatus.READY_FOR_PICKUP);
            order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
            order.setRider(rider);
            order.setRiderFeePaidAt(null);
            order.setFlaggedAt(com.wegotcha.backend.common.ManilaTime.now());
            order.setFlagReason("RIDER_FEE_UNPAID");
            if (byAdmin) actAsAdmin(); else as(owner);
            assertNull((byAdmin ? service.markRiderFeePaid(50L) : service.riderFeePaid(50L)).getFlaggedAt());
        }
    }

    @Test
    void payingTheDeliveryFeeKeepsAnotherProblemOpen() {
        stored(MerchantOrderStatus.READY_FOR_PICKUP);
        order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        order.setRider(rider);
        order.setFlaggedAt(com.wegotcha.backend.common.ManilaTime.now());
        order.setFlagReason("STORE_NOT_THERE");
        actAsAdmin();
        assertNotNull(service.markRiderFeePaid(50L).getFlaggedAt());
    }

    @Test
    void anOpenOrderSomeoneReportedCannotBeMarkedChecked() {
        actAsAdmin();
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        order.setFlagReason("CLIENT_NOT_RECEIVED");
        order.setFlaggedAt(com.wegotcha.backend.common.ManilaTime.now());
        var e = assertThrows(ResponseStatusException.class, () -> service.markChecked(50L));
        assertEquals(409, e.getStatusCode().value());
        assertNotNull(order.getFlaggedAt());
    }

    @Test
    void onlyAnAdminCanMarkAnOrderChecked() {
        when(currentUser.get()).thenReturn(owner);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.markChecked(50L)).getStatusCode().value());
    }

    @Test
    void mineListsTheClientsOrders() {
        when(currentUser.requireNonAdmin()).thenReturn(client);
        when(orderRepo.findByClientIdOrderByCreatedAtDesc(eq(9L), any())).thenReturn(new PageImpl<>(List.of(order)));
        assertEquals(1, service.mine(0, 20).getTotalElements());
    }

    @Test
    void merchantOrdersShowsEveryStatusToTheOwner() {
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(merchantRepo.findByOwnerId(5L)).thenReturn(Optional.of(merchant));
        when(orderRepo.findByMerchantIdOrderByCreatedAtDesc(eq(1L), any())).thenReturn(new PageImpl<>(List.of(order)));
        assertEquals(1, service.merchantOrders(0, 20, null).getTotalElements());
    }

    @Test
    void merchantOrdersForAUserWithoutAStoreIsAPagedEmptyPage() {
        when(currentUser.requireNonAdmin()).thenReturn(client);
        when(merchantRepo.findByOwnerId(9L)).thenReturn(Optional.empty());
        var page = service.merchantOrders(0, 20, null);
        assertEquals(0, page.getTotalElements());
        assertTrue(page.getPageable().isPaged()); // an unpaged page fails JSON serialization
    }


    // ---- place ----

    private CreateMerchantOrderRequest placeReq(RiderPaymentMethod pm) {
        CreateOrderItemRequest item = new CreateOrderItemRequest();
        item.setProductId(7L);
        item.setQuantity(2);
        CreateMerchantOrderRequest r = new CreateMerchantOrderRequest();
        r.setMerchantId(1L);
        r.setItems(List.of(item));
        r.setPaymentMethod(pm);
        r.setCity("Town");
        r.setDropoff(new PinDTO(14.6, 121.0, "Home"));
        return r;
    }

    private void placeSetup() {
        merchant.setIsVerified(true);
        merchant.setIsActive(true);
        merchant.setIsOpen(true);
        merchant.setLat(14.5);
        merchant.setLng(121.0);
        merchant.setCompletionFeePercent(10);
        owner.setGigCoins(100);
        merchant.setProducts(new java.util.ArrayList<>(List.of(
            MerchantProduct.builder().id(7L).name("Adobo").price(100.0).inStock(true).build())));
        when(settings.isMerchantsEnabled()).thenReturn(true);
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        when(merchantRepo.findWithProductsById(1L)).thenReturn(Optional.of(merchant));
        when(currentUser.requireNonAdmin()).thenReturn(client);
        when(riders.hasCoverage(14.5, 121.0)).thenReturn(true);
        when(calculator.quote(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
            .thenReturn(DeliveryQuoteDTO.builder().distanceKm(1.2).distanceEstimated(true).deliveryFee(39).build());
        when(orderRepo.save(any(MerchantOrder.class))).thenAnswer(i -> { MerchantOrder o = i.getArgument(0); if (o.getId() == null) o.setId(5L); return o; });
    }

    @Test
    void placeFreezesQuoteAndSetsMerchantDeadline() {
        placeSetup();
        MerchantOrderDTO dto = service.place(placeReq(RiderPaymentMethod.ONLINE_PAYMENT));
        assertEquals(MerchantOrderStatus.PENDING_MERCHANT, dto.getStatus());
        assertEquals(39, dto.getDeliveryFee());
        assertEquals(1.2, dto.getDistanceKm());
        assertTrue(dto.getDistanceEstimated());
        assertEquals(259.0, dto.getTotalPayable());
        assertEquals(20, dto.getFeeGigCoins());
        assertEquals(20.0, dto.getServiceFee());
        long mins = java.time.Duration.between(dto.getStatusChangedAt(), dto.getMerchantDeadline()).toMinutes();
        assertEquals(10, mins);
    }

    @Test
    void placeWithoutRiderCoverageIs409() {
        placeSetup();
        when(riders.hasCoverage(14.5, 121.0)).thenReturn(false);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.place(placeReq(RiderPaymentMethod.ONLINE_PAYMENT)));
        assertEquals(409, e.getStatusCode().value());
        assertEquals("No riders serve this area yet", e.getReason());
    }

    @Test
    void placeCodWhenLockedIs400() {
        placeSetup();
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Complete 3 more paid orders to unlock COD"))
            .when(codPolicy).requireAllowed(client, 259.0);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.place(placeReq(RiderPaymentMethod.COD)));
        assertEquals(400, e.getStatusCode().value());
    }

    @Test
    void placeWithInsufficientMerchantGigCoinsKeepsTheOldMessage() {
        placeSetup();
        owner.setGigCoins(10);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.place(placeReq(RiderPaymentMethod.ONLINE_PAYMENT)));
        assertEquals(409, e.getStatusCode().value());
        assertEquals("This store can't take orders right now", e.getReason());
        verify(lowBalance).refused(owner, "orders", "A customer tried to order from Ana Store");
    }

    // ---- merchant ----

    @org.junit.jupiter.api.BeforeEach
    void pinCloud() { com.wegotcha.backend.common.UploadUrl.configure("cloudinary://k:s@c"); }

    private void as(User u) { when(currentUser.requireNonAdmin()).thenReturn(u); when(currentUser.get()).thenReturn(u); }

    private MerchantOrder stored(MerchantOrderStatus st) {
        order.setStatus(st);
        when(orderRepo.findByIdForUpdate(50L)).thenReturn(Optional.of(order));
        when(orderRepo.findById(50L)).thenReturn(Optional.of(order));
        when(orderRepo.save(any(MerchantOrder.class))).thenAnswer(i -> i.getArgument(0));
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        return order;
    }

    private void withRider(PartnerRider r) {
        order.setRider(r);
        when(riders.requireActiveRider(riderUser)).thenReturn(rider);
        when(riders.requireRider(riderUser)).thenReturn(rider);
        as(riderUser);
    }

    @Test
    void confirmByNonOwnerIs403() {
        stored(MerchantOrderStatus.PENDING_MERCHANT);
        as(stranger);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.confirm(50L)).getStatusCode().value());
    }

    @Test
    void ownerConfirmStartsTheRiderSearch() {
        stored(MerchantOrderStatus.PENDING_MERCHANT);
        order.setMerchantDeadline(com.wegotcha.backend.common.ManilaTime.now().plusMinutes(5));
        as(owner);
        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, service.confirm(50L).getStatus());
        assertNotNull(order.getSearchStartedAt());
        assertNotNull(order.getStatusChangedAt());
    }

    // ---- accept ----

    @Test
    void acceptingADeliveryNeedsAVerifiedId() {
        riderUser.setIdVerifiedAt(null);
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        withRider(null);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.accept(50L)).getStatusCode().value());
        verify(orderRepo, never()).claim(any(), any(), any(), any(), any());
    }

    @Test
    void acceptThatLosesTheClaimIs409AnotherRiderTookThis() {
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        withRider(null);
        when(orderRepo.claim(eq(50L), eq(rider), any(), any(), any())).thenReturn(0);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.accept(50L));
        assertEquals(409, e.getStatusCode().value());
        assertEquals("Another rider took this", e.getReason());
    }

    @Test
    void acceptOnlineGoesToPendingPaymentWithADeadline() {
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        withRider(null);
        var next = org.mockito.ArgumentCaptor.forClass(MerchantOrderStatus.class);
        var deadline = org.mockito.ArgumentCaptor.forClass(java.time.LocalDateTime.class);
        var now = org.mockito.ArgumentCaptor.forClass(java.time.LocalDateTime.class);
        when(orderRepo.claim(eq(50L), eq(rider), next.capture(), deadline.capture(), now.capture())).thenReturn(1);
        service.accept(50L);
        assertEquals(MerchantOrderStatus.PENDING_PAYMENT, next.getValue());
        assertEquals(10, java.time.Duration.between(now.getValue(), deadline.getValue()).toMinutes());
    }

    @Test
    void acceptCodGoesStraightToPreparing() {
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        withRider(null);
        var next = org.mockito.ArgumentCaptor.forClass(MerchantOrderStatus.class);
        var deadline = org.mockito.ArgumentCaptor.forClass(java.time.LocalDateTime.class);
        when(orderRepo.claim(eq(50L), eq(rider), next.capture(), deadline.capture(), any())).thenReturn(1);
        service.accept(50L);
        assertEquals(MerchantOrderStatus.PREPARING, next.getValue());
        assertNull(deadline.getValue());
    }

    /** claim() is a bulk update, which skips OrderSaved. Touching the order makes it save, so the progress bar moves. */
    @Test
    void acceptTouchesTheOrderSoTheProgressBarMoves() {
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        withRider(null);
        order.setUpdatedAt(java.time.LocalDateTime.of(2026, 1, 1, 0, 0));
        when(orderRepo.claim(eq(50L), eq(rider), any(), any(), any())).thenReturn(1);
        service.accept(50L);
        assertTrue(order.getUpdatedAt().getYear() > 2026 || order.getUpdatedAt().getMonthValue() > 1);
    }

    @Test
    void riderAtTheActiveLimitCannotAccept() {
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        withRider(null);
        when(orderRepo.countActiveForRider(3L)).thenReturn(1L);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.accept(50L)).getStatusCode().value());
        verify(orderRepo, never()).claim(any(), any(), any(), any(), any());
    }

    // ---- payment ----

    private SubmitPaymentRequest pay() {
        SubmitPaymentRequest r = new SubmitPaymentRequest();
        r.setReferenceNumber(" 123456 ");
        r.setProofUrl("https://res.cloudinary.com/c/proof.jpg");
        return r;
    }

    @Test
    void submitPaymentOnASearchingOrderIs409AndAttachesNothing() {
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        as(client);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.submitPayment(50L, pay())).getStatusCode().value());
        assertNull(order.getReferenceNumber());
        assertNull(order.getPaymentSubmittedAt());
    }

    @Test
    void submitPaymentByNonClientIs403() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        as(stranger);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.submitPayment(50L, pay())).getStatusCode().value());
    }

    @Test
    void clientSubmitsPaymentWhileARiderIsAttached() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        order.setPaymentDeadline(com.wegotcha.backend.common.ManilaTime.now().plusMinutes(5));
        as(client);
        MerchantOrderDTO dto = service.submitPayment(50L, pay());
        assertEquals("123456", dto.getReferenceNumber());
        assertNotNull(dto.getPaymentSubmittedAt());
        assertEquals("0918", dto.getMerchantGcashNumber()); // the client pays the store
    }

    @Test
    void storeGcashIsOnlyForTheClientWhilePaying() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        assertEquals("0918", service.toDto(order, client).getMerchantGcashNumber());
        assertNull(service.toDto(order, owner).getMerchantGcashNumber());
        assertNull(service.toDto(order, riderUser).getMerchantGcashNumber());
        assertEquals("ABC123", service.toDto(order, client).getRider().plateNumber());
        order.setStatus(MerchantOrderStatus.PREPARING);
        assertNull(service.toDto(order, client).getMerchantGcashNumber());
    }

    @Test
    void notReceivedOnceResetsThePaymentThenSecondCancelsAndFlags() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        withRider(rider);
        as(owner);
        order.setPaymentSubmittedAt(com.wegotcha.backend.common.ManilaTime.now());
        order.setReferenceNumber("111");
        User admin = User.builder().id(1L).role(Role.ADMIN).build();
        when(userRepo.findByRole(Role.ADMIN)).thenReturn(List.of(admin));
        MerchantOrderDTO first = service.notReceived(50L);
        verify(notifications, never()).notify(eq(admin), any(), any(), any(), any(), any(), any());
        assertEquals(MerchantOrderStatus.PENDING_PAYMENT, first.getStatus());
        assertNull(first.getPaymentSubmittedAt());
        assertNotNull(first.getPaymentDeadline());
        assertEquals(1, first.getNotReceivedCount());

        order.setPaymentSubmittedAt(com.wegotcha.backend.common.ManilaTime.now());
        MerchantOrderDTO second = service.notReceived(50L);
        assertEquals(MerchantOrderStatus.CANCELLED, second.getStatus());
        assertEquals("PAYMENT_DISPUTE", second.getFlagReason());
        assertNotNull(second.getFlaggedAt());
        verify(notifications).notify(eq(admin), any(), any(), eq("Payment problem"), contains("#50"), any(), any());
    }

    @Test
    void confirmPaymentMovesToPreparing() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        withRider(rider);
        as(owner);
        order.setPaymentSubmittedAt(com.wegotcha.backend.common.ManilaTime.now());
        MerchantOrderDTO dto = service.confirmPayment(50L);
        assertEquals(MerchantOrderStatus.PREPARING, dto.getStatus());
        assertNotNull(dto.getPaymentConfirmedAt());
    }

    @Test
    void anotherStoresOrderIs403() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(otherRider);
        as(stranger);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.confirmPayment(50L)).getStatusCode().value());
    }

    @Test
    void pickedUpNeedsTheDeliveryFeeHandedOver() {
        stored(MerchantOrderStatus.READY_FOR_PICKUP);
        order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        withRider(rider);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.pickedUp(50L)).getStatusCode().value());
        order.setRiderFeeReportedAt(com.wegotcha.backend.common.ManilaTime.now());
        assertEquals(MerchantOrderStatus.PICKED_UP, service.pickedUp(50L).getStatus());
    }

    @Test
    void storeMarksTheDeliveryFeeHandedOver() {
        stored(MerchantOrderStatus.READY_FOR_PICKUP);
        order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        order.setRider(rider);
        as(owner);
        MerchantOrderDTO dto = service.riderFeePaid(50L);
        assertNotNull(dto.getRiderFeePaidAt());
    }

    @Test
    void codNeverOwesAStoreDeliveryFee() {
        stored(MerchantOrderStatus.READY_FOR_PICKUP);
        order.setPaymentMethod(RiderPaymentMethod.COD);
        order.setRider(rider);
        as(owner);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.riderFeePaid(50L)).getStatusCode().value());
    }

    // ---- cancel / drop ----

    @Test
    void clientCancelsBeforeARiderIsAttachedAndBeforePaying() {
        stored(MerchantOrderStatus.SEARCHING_RIDER);
        as(client);
        assertEquals(MerchantOrderStatus.CANCELLED, service.cancelByClient(50L).getStatus());
    }

    @Test
    void cancelAfterPaymentSubmittedIs409() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        order.setPaymentSubmittedAt(com.wegotcha.backend.common.ManilaTime.now());
        as(client);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.cancelByClient(50L)).getStatusCode().value());
        assertEquals(MerchantOrderStatus.PENDING_PAYMENT, order.getStatus());
    }

    @Test
    void dropAfterPaymentSubmittedIs409() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        withRider(rider);
        order.setPaymentSubmittedAt(com.wegotcha.backend.common.ManilaTime.now());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.drop(50L)).getStatusCode().value());
    }

    @Test
    void dropBeforePaymentReturnsTheOrderToSearch() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        withRider(rider);
        MerchantOrderDTO dto = service.drop(50L);
        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, dto.getStatus());
        assertNull(dto.getRider());
        assertEquals(riderUser.getId(), order.getFormerRiderUserId());
    }

    // ---- delivered ----

    /** The rider is on the way; the client is the caller. */
    private void onTheWay() {
        stored(MerchantOrderStatus.PICKED_UP);
        withRider(rider);
        when(userRepo.findByIdForUpdate(5L)).thenReturn(Optional.of(owner));
        when(currentUser.requireNonAdmin()).thenReturn(client);
        when(currentUser.get()).thenReturn(client);
    }

    private void verifyFeeCharged(int times) {
        verify(ledger, times(times)).chargeFee(eq(owner), eq(46), eq(TransactionType.COMPLETION_DEDUCTION_MERCHANT),
            anyString(), isNull(), eq("/orders/50"));
    }

    @Test
    void theClientsCodeDeliversTheOrderAndChargesTheStoreFeeOnce() {
        stored(MerchantOrderStatus.PICKED_UP);
        withRider(rider);
        when(userRepo.findByIdForUpdate(5L)).thenReturn(Optional.of(owner));
        MerchantOrderDTO dto = service.delivered(50L);
        assertEquals(MerchantOrderStatus.DELIVERED, dto.getStatus());
        assertNotNull(dto.getDeliveredAt());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.delivered(50L)).getStatusCode().value());
        verifyFeeCharged(1);
        when(currentUser.get()).thenReturn(client); // too late to say it never came
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.reportNotDelivered(50L)).getStatusCode().value());
    }

    @Test
    void onlyAdminDeliversWithoutACodeAndOnlyTheClientReports() {
        onTheWay();
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.confirmDelivered(50L)).getStatusCode().value());
        when(currentUser.get()).thenReturn(riderUser);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.confirmDelivered(50L)).getStatusCode().value());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.reportNotDelivered(50L)).getStatusCode().value());
        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertEquals(MerchantOrderStatus.DELIVERED, service.confirmDelivered(50L).getStatus());
        verifyFeeCharged(1);
    }

    @Test
    void riderAndStoreReportWhoIsNotThereAndPickingUpSettlesIt() {
        String CLOSED = "https://res.cloudinary.com/c/closed.jpg";
        merchant.setLat(15.25); merchant.setLng(120.55);
        rider.setLastLat(15.25); rider.setLastLng(120.55);
        rider.setLocationUpdatedAt(com.wegotcha.backend.common.ManilaTime.now());
        stored(MerchantOrderStatus.READY_FOR_PICKUP);
        withRider(rider);
        order.setRiderFeePaidAt(com.wegotcha.backend.common.ManilaTime.now());
        assertEquals("STORE_NOT_THERE", service.reportNotThere(50L, CLOSED).getFlagReason());
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        assertEquals("STORE_NOT_THERE", service.reportNotThere(50L, CLOSED).getFlagReason()); // the first report stands
        when(currentUser.requireNonAdmin()).thenReturn(stranger);
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.reportNotThere(50L, CLOSED)).getStatusCode().value());
        when(currentUser.requireNonAdmin()).thenReturn(riderUser);
        assertNull(service.pickedUp(50L).getFlagReason());
        verify(notifications).notify(eq(order.getClient()), any(), any(), eq("Order on the way"), contains("Show delivery code"), eq("/orders/50"), any());
        assertEquals("CLIENT_NOT_THERE", service.reportNotThere(50L, CLOSED).getFlagReason());
    }

    @Test
    void closingBecauseTheClientWasNotThereNamesNoAmount() {
        onTheWay();
        order.setFlagReason("CLIENT_NOT_THERE");
        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertEquals(MerchantOrderStatus.CANCELLED, service.closeUndelivered(50L).getStatus());
        for (User to : List.of(client, owner, riderUser)) {
            verify(notifications).notify(eq(to), any(), any(), eq("Order cancelled"),
                eq("Admin closed order #50 because the client was not there. Admin will contact you about any payment."
                    + (to == client ? " Cash on delivery is off for you for 6 months." : "")), anyString(), eq("order-cancelled:50"));
        }
        verifyFeeCharged(0);
    }

    @Test
    void notReceivedGoesToAdminWhoCanStillMarkItDelivered() {
        onTheWay();
        when(userRepo.findByRole(Role.ADMIN)).thenReturn(List.of(User.builder().id(1L).role(Role.ADMIN).build()));
        MerchantOrderDTO dto = service.reportNotDelivered(50L);
        assertEquals(MerchantOrderStatus.PICKED_UP, dto.getStatus());
        assertEquals("CLIENT_NOT_RECEIVED", dto.getFlagReason());
        assertNotNull(dto.getFlaggedAt());
        verify(notifications).notify(argThat(u -> u != null && u.getId() == 1L), any(), any(), any(), any(), eq("/admin"), any());
        verifyFeeCharged(0);

        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertEquals(MerchantOrderStatus.DELIVERED, service.confirmDelivered(50L).getStatus());
        assertNull(order.getFlaggedAt());
        verifyFeeCharged(1);
    }

    @Test
    void adminClosesAnOrderThatNeverArrivedWithoutAFee() {
        onTheWay();
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.closeUndelivered(50L)).getStatusCode().value());
        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.closeUndelivered(50L)).getStatusCode().value());
        order.setFlagReason("CLIENT_NOT_RECEIVED");
        order.setFlaggedAt(com.wegotcha.backend.common.ManilaTime.now());
        assertEquals(MerchantOrderStatus.CANCELLED, service.closeUndelivered(50L).getStatus());
        assertNull(order.getFlaggedAt());
        verifyFeeCharged(0);
    }

    private void closedAsNeverArrived() {
        order.setFlagReason("CLIENT_NOT_RECEIVED");
        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        service.closeUndelivered(50L);
    }

    private void verifyClosedAlert(User to, String money) {
        verify(notifications).notify(eq(to), any(), any(), eq("Order cancelled"),
            eq("Admin closed order #50 because it did not arrive. " + money), anyString(), eq("order-cancelled:50"));
    }

    @Test
    void anUndeliveredCodOrderIsTheRidersLoss() {
        order.setServiceFee(46.0);
        onTheWay();
        closedAsNeverArrived();
        verifyClosedAlert(client, "You don't need to pay.");
        verifyClosedAlert(owner, "Keep the ₱501.50 the rider paid you.");
        verifyClosedAlert(riderUser, "The ₱501.50 you paid the store will not be returned.");
    }

    @Test
    void anUndeliveredGcashOrderIsRepaidByTheRiderThroughTheStore() {
        order.setServiceFee(46.0);
        order.setItemSubtotal(455.0);
        order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        order.setRiderFeePaidAt(com.wegotcha.backend.common.ManilaTime.now());
        onTheWay();
        closedAsNeverArrived();
        verifyClosedAlert(client, "The store will return your ₱540.");
        verifyClosedAlert(owner, "Return ₱540 to the client. The rider must pay you ₱540.");
        verifyClosedAlert(riderUser, "Pay the store ₱540.");
    }

    @Test
    void aRiderWhoNeverGotTheDeliveryFeeDoesNotRepayIt() {
        order.setServiceFee(46.0);
        order.setItemSubtotal(455.0);
        order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        onTheWay();
        closedAsNeverArrived();
        verifyClosedAlert(owner, "Return ₱540 to the client. The rider must pay you ₱501.");
        verifyClosedAlert(riderUser, "Pay the store ₱501.");
    }

    @Test
    void riderLocationStopsOnceHandedOver() {
        rider.setLastLat(14.5);
        rider.setLastLng(121.0);
        order.setRider(rider);
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        assertNotNull(service.toDto(order, client).getRiderLocation());
        order.setRiderDeliveredAt(com.wegotcha.backend.common.ManilaTime.now());
        assertNull(service.toDto(order, client).getRiderLocation());
    }

    @Test
    void releasePrePaymentSendsUnpaidOrdersBackToSearch() {
        order.setStatus(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        when(orderRepo.findByRiderIdAndStatusAndPaymentSubmittedAtIsNull(3L, MerchantOrderStatus.PENDING_PAYMENT))
            .thenReturn(List.of(order));
        new RiderOrderReleaserImpl(orderRepo, dispatch, notifications, com.wegotcha.backend.support.TestStaff.none()).releasePrePayment(3L);
        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, order.getStatus());
        assertNull(order.getRider());
    }

    @Test
    void releaseCandidateQueryIsRowLockedSoAPaymentSubmittedMeanwhileDropsOut() throws Exception {
        var lock = MerchantOrderRepository.class.getMethod("findByRiderIdAndStatusAndPaymentSubmittedAtIsNull",
            Long.class, MerchantOrderStatus.class).getAnnotation(org.springframework.data.jpa.repository.Lock.class);
        assertNotNull(lock);
        assertEquals(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE, lock.value());
        order.setStatus(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        when(orderRepo.findByRiderIdAndStatusAndPaymentSubmittedAtIsNull(3L, MerchantOrderStatus.PENDING_PAYMENT))
            .thenReturn(List.of());
        new RiderOrderReleaserImpl(orderRepo, dispatch, notifications, com.wegotcha.backend.support.TestStaff.none()).releasePrePayment(3L);
        verify(orderRepo, never()).findById(any());
        verify(orderRepo, never()).save(any());
    }

    @Test
    void confirmAndRejectOnAPendingPaymentOrderAre409AndLeaveItUnchanged() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        order.setRider(rider);
        order.setPaymentDeadline(com.wegotcha.backend.common.ManilaTime.now().plusMinutes(5));
        as(owner);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.confirm(50L)).getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.reject(50L, "no")).getStatusCode().value());
        assertEquals(MerchantOrderStatus.PENDING_PAYMENT, order.getStatus());
        assertSame(rider, order.getRider());
        assertNotNull(order.getPaymentDeadline());
    }

    @Test
    void readyOnlyFromPreparing() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        as(owner);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.ready(50L)).getStatusCode().value());
    }

    // ---- dispatch + rider location privacy ----

    @Test
    void ownerConfirmPushesToNearbyRidersAndResetsTheRing() {
        stored(MerchantOrderStatus.PENDING_MERCHANT);
        order.setMerchantDeadline(com.wegotcha.backend.common.ManilaTime.now().plusMinutes(5));
        order.setRingWidenedAt(com.wegotcha.backend.common.ManilaTime.now());
        as(owner);
        service.confirm(50L);
        assertNull(order.getRingWidenedAt());
        verify(dispatch).dispatch(order);
    }

    @Test
    void dropPushesTheReleasedOrderAgain() {
        stored(MerchantOrderStatus.PENDING_PAYMENT);
        withRider(rider);
        service.drop(50L);
        verify(dispatch).dispatch(order);
    }

    @Test
    void placeIs403WhenRidersAreOff() {
        placeSetup();
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().ridersEnabled(false).build());
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.place(placeReq(RiderPaymentMethod.ONLINE_PAYMENT)));
        assertEquals(403, e.getStatusCode().value());
        assertEquals("Partner Riders are not available right now", e.getReason());
    }

    @Test
    void riderLocationVisibleOnlyToClientAndOwnerWhileActive() {
        rider.setLastLat(14.51);
        rider.setLastLng(121.01);
        rider.setLocationUpdatedAt(com.wegotcha.backend.common.ManilaTime.now());
        order.setRider(rider);
        for (MerchantOrderStatus st : List.of(MerchantOrderStatus.PENDING_PAYMENT, MerchantOrderStatus.PREPARING,
                MerchantOrderStatus.READY_FOR_PICKUP, MerchantOrderStatus.PICKED_UP)) {
            order.setStatus(st);
            for (User ok : List.of(client, owner, riderUser)) {
                RiderLocationDTO loc = service.toDto(order, ok).getRiderLocation();
                assertNotNull(loc, st + " for " + ok.getId());
                assertEquals(14.51, loc.lat());
            }
            assertNull(service.toDto(order, stranger).getRiderLocation());
        }
        for (MerchantOrderStatus st : List.of(MerchantOrderStatus.DELIVERED, MerchantOrderStatus.CANCELLED,
                MerchantOrderStatus.EXPIRED, MerchantOrderStatus.REJECTED_BY_MERCHANT, MerchantOrderStatus.SEARCHING_RIDER)) {
            order.setStatus(st);
            assertNull(service.toDto(order, client).getRiderLocation(), st.name());
            assertNull(service.toDto(order, owner).getRiderLocation(), st.name());
            assertNull(service.toDto(order, riderUser).getRiderLocation(), st.name());
        }
    }

    @Test
    void dtoCarriesTheClientsDropoffPin() {
        order.setDropoffLat(14.6);
        order.setDropoffLng(121.2);
        MerchantOrderDTO dto = service.toDto(order, client);
        assertEquals(14.6, dto.getDropoffLat());
        assertEquals(121.2, dto.getDropoffLng());
    }

    @Test
    void canReportRiderOnlyOnceClientPaidOrOrderIsCod() {
        order.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        assertFalse(service.toDto(order, client).getCanReportRider());
        order.setPaymentSubmittedAt(com.wegotcha.backend.common.ManilaTime.now());
        assertTrue(service.toDto(order, client).getCanReportRider());
        order.setPaymentSubmittedAt(null);
        order.setPaymentMethod(RiderPaymentMethod.COD);
        assertTrue(service.toDto(order, client).getCanReportRider());
    }

    @Test
    void anOrderNeedsTheClientsNumber() {
        when(settings.isMerchantsEnabled()).thenReturn(true);
        SystemSettings on = new SystemSettings();
        on.setRidersEnabled(true);
        when(settings.getOrCreate()).thenReturn(on);
        merchant.setIsVerified(true);
        when(merchantRepo.findWithProductsById(1L)).thenReturn(Optional.of(merchant));
        client.setPhone(null);
        when(currentUser.requireNonAdmin()).thenReturn(client);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.place(placeReq(RiderPaymentMethod.COD)));
        assertTrue(e.getReason().startsWith("Add your mobile number first."), e.getReason());
        verify(orderRepo, never()).save(any());
    }

    @Test
    void onlyTheRiderCarryingTheOrderSeesTheClientsNumber() {
        order.setRider(rider);
        for (MerchantOrderStatus status : MerchantOrderStatus.values()) {
            order.setStatus(status);
            assertEquals(MerchantOrderService.ACTIVE_WITH_RIDER.contains(status) ? "09170000009" : null,
                service.toDto(order, riderUser).getClientPhone(), status.name());
            for (User other : List.of(owner, client, otherRider.getUser(), stranger)) assertNull(service.toDto(order, other).getClientPhone());
            assertNull(service.toDto(order, null).getClientPhone());
        }
    }
}
