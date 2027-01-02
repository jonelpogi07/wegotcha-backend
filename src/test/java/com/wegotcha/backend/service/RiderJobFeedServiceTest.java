package com.wegotcha.backend.service;

import com.wegotcha.backend.support.TestSettings;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.RiderJobDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import com.wegotcha.backend.dto.RiderHistoryItemDTO;
import com.wegotcha.backend.dto.RiderSummaryDTO;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RiderJobFeedServiceTest {
    private final MerchantOrderRepository merchantRepo = mock(MerchantOrderRepository.class);
    private final PartnerRiderService riders = mock(PartnerRiderService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final RoadDistanceService roads = mock(RoadDistanceService.class);
    private final BlockService blocks = mock(BlockService.class);
    private final RiderJobFeedService service = new RiderJobFeedService(merchantRepo, riders, currentUser, com.wegotcha.backend.support.TestStaff.none(), TestSettings.defaults(), mock(com.wegotcha.backend.repository.MerchantProductRepository.class), roads, blocks, new com.wegotcha.backend.service.RiderDropRules(org.mockito.Mockito.mock(com.wegotcha.backend.repository.RiderDropRepository.class)));

    // Rider stands at 14.5000, 121.0000. One degree of latitude is about 111 km.
    private static final double LAT = 14.5, LNG = 121.0;
    private final User riderUser = User.builder().id(31L).role(Role.USER).build();
    private final PartnerRider rider = PartnerRider.builder().id(3L).user(riderUser).isAvailable(true).build();
    private final User client = User.builder().id(9L).role(Role.USER).build();
    private final User owner = User.builder().id(5L).role(Role.USER).build();

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(riderUser);
        when(riders.requireActiveRider(riderUser)).thenReturn(rider);
        when(riders.requireRider(riderUser)).thenReturn(rider);
        // Roads are twice the straight line here, so a test can tell them apart.
        when(roads.kmToEach(anyDouble(), anyDouble(), any())).thenAnswer(i -> i.<List<double[]>>getArgument(2).stream()
            .map(p -> 2 * com.wegotcha.backend.common.GeoUtil.haversineKm(i.getArgument(0), i.getArgument(1), p[0], p[1])).toList());
    }

    private static double northKm(double km) { return LAT + km / 111.195; }

    private MerchantOrder deliveryAt(double km, int searchingMinutes) {
        Merchant m = Merchant.builder().id(1L).owner(owner).name("Ana Store").lat(northKm(km)).lng(LNG).build();
        return MerchantOrder.builder().id(50L).merchant(m).client(client).itemSubtotal(200.0).deliveryFee(49)
            .distanceKm(2.0).dropoffLabel("Home").paymentMethod(RiderPaymentMethod.ONLINE_PAYMENT)
            .status(MerchantOrderStatus.SEARCHING_RIDER)
            .searchStartedAt(ManilaTime.now().minusMinutes(searchingMinutes)).build();
    }

    private List<RiderJobDTO> feed(MerchantOrder... orders) {
        when(merchantRepo.findSearching()).thenReturn(List.of(orders));
        return service.available(LAT, LNG);
    }

    @Test
    void onlyPickupsWithinTheDeliveryLimitAreShown() {
        assertEquals(1, feed(deliveryAt(14, 0)).size());
        assertEquals(0, feed(deliveryAt(60, 0)).size());
    }

    @Test
    void aWiderRadiusForStoresWidensWhatRidersSee() {
        assertEquals(15.0, com.wegotcha.backend.domain.SystemSettings.builder().build().riderPickupKm());
        assertEquals(30.0, com.wegotcha.backend.domain.SystemSettings.builder().riderDispatchRadiusKm(30.0).build().riderPickupKm());
    }

    @Test
    void withoutAPinSentTheLastKnownPlaceDecides() {
        rider.setLastLat(LAT);
        rider.setLastLng(LNG);
        when(merchantRepo.findSearching()).thenReturn(List.of(deliveryAt(60, 0), deliveryAt(3, 0)));
        assertEquals(1, service.available(null, null).size());
    }

    @Test
    void nearestPickupComesFirstWhenTheRiderIsLocated() {
        MerchantOrder far = deliveryAt(8, 1);
        MerchantOrder near = deliveryAt(1, 5);
        near.setId(51L);
        assertEquals(List.of(51L, 50L), feed(far, near).stream().map(RiderJobDTO::id).toList());
    }

    @Test
    void worksWithoutALocationAndKeepsOldestFirst() {
        MerchantOrder oldest = deliveryAt(8, 9);
        MerchantOrder newest = deliveryAt(1, 1);
        newest.setId(51L);
        when(merchantRepo.findSearching()).thenReturn(List.of(oldest, newest));
        List<RiderJobDTO> jobs = service.available(null, null);
        assertEquals(List.of(50L, 51L), jobs.stream().map(RiderJobDTO::id).toList());
        assertEquals(0.0, jobs.get(0).distanceToPickupKm());
        verify(riders, never()).updateLocation(anyDouble(), anyDouble());
    }

    @Test
    void unavailableRiderGets403AndTheirLocationIsNotStored() {
        rider.setIsAvailable(false);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.available(LAT, LNG));
        assertEquals(403, e.getStatusCode().value());
        assertEquals("Turn on availability to see jobs", e.getReason());
        verify(riders, never()).updateLocation(anyDouble(), anyDouble());
    }

    @Test
    void feedStoresTheRidersPinAsTheirLastLocation() {
        feed();
        verify(riders).updateLocation(LAT, LNG);
    }

    @Test
    void feedListsOnlyDeliveryJobs() {
        MerchantOrder order = deliveryAt(1.5, 5);
        order.setServiceFee(20.0);
        order.setFeePercent(10);
        List<RiderJobDTO> jobs = feed(order);
        assertEquals(List.of("DELIVERY"), jobs.stream().map(RiderJobDTO::kind).toList());
        RiderJobDTO delivery = jobs.get(0);
        assertEquals("Ana Store", delivery.pickupLabel());
        assertEquals(269.0, delivery.orderTotal());
        assertEquals(200.0, delivery.itemSubtotal());
        assertEquals(20.0, delivery.serviceFee());
        assertEquals(10, delivery.feePercent());
        assertEquals(49, delivery.deliveryFee());
        assertEquals(2.0, delivery.tripKm());
    }

    @Test
    void legacyOrderWithoutServiceFeeStillShowsTheClientTotal() {
        RiderJobDTO delivery = feed(deliveryAt(1.5, 5)).get(0);
        assertEquals(249.0, delivery.orderTotal());
        assertEquals(200.0, delivery.itemSubtotal());
        assertEquals(0.0, delivery.serviceFee());
        assertNull(delivery.feePercent());
    }

    @Test
    void ordersFromTheRidersOwnAccountAreNotOffered() {
        MerchantOrder mine = deliveryAt(1, 5);
        mine.setClient(riderUser);
        assertTrue(feed(mine).isEmpty());
    }

    @Test
    void activeListsTheRidersNonTerminalOrders() {
        rider.setLastLat(LAT);
        rider.setLastLng(LNG);
        when(merchantRepo.findForRider(3L, MerchantOrderService.ACTIVE_WITH_RIDER)).thenReturn(List.of(deliveryAt(1, 5)));
        assertEquals(List.of("DELIVERY"), service.active().stream().map(RiderJobDTO::kind).toList());
    }

    @Test
    void theWayToTheStoreIsMeasuredByRoadUntilPickup() {
        assertEquals(6.0, feed(deliveryAt(3, 0)).get(0).distanceToPickupKm(), 0.01);
        rider.setLastLat(LAT);
        rider.setLastLng(LNG);
        MerchantOrder carried = deliveryAt(1, 5), next = deliveryAt(2, 5);
        carried.setStatus(MerchantOrderStatus.PICKED_UP);
        next.setStatus(MerchantOrderStatus.READY_FOR_PICKUP);
        when(merchantRepo.findForRider(3L, MerchantOrderService.ACTIVE_WITH_RIDER)).thenReturn(List.of(carried, next));
        List<RiderJobDTO> jobs = service.active();
        assertEquals(0.0, jobs.get(0).distanceToPickupKm());
        assertEquals(4.0, jobs.get(1).distanceToPickupKm(), 0.01);
    }

    // ---- history + summary ----
    private Page<MerchantOrder> noHistory() { return new PageImpl<>(List.of()); }

    private Pageable historyCall(LocalDate from, LocalDate to, String payment, String sort, int page, int size, String q, MerchantOrderStatus status) {
        when(merchantRepo.findRiderHistory(any(), any(), anyBoolean(), any(), any(), any(), any(), any())).thenReturn(noHistory());
        service.history(from, to, status, payment, q, sort, page, size);
        ArgumentCaptor<Pageable> p = ArgumentCaptor.forClass(Pageable.class);
        verify(merchantRepo).findRiderHistory(eq(3L), any(), anyBoolean(), any(), any(), any(), any(), p.capture());
        return p.getValue();
    }

    @Test
    void historyPageSizeDefaultsAreClampedToFifty() {
        assertEquals(50, historyCall(null, null, null, "newest", 0, 500, null, null).getPageSize());
    }

    @Test
    void historyWindowIsManilaDaysInclusiveAndSameDayIsOneDay() {
        when(merchantRepo.findRiderHistory(any(), any(), anyBoolean(), any(), any(), any(), any(), any())).thenReturn(noHistory());
        LocalDate d = LocalDate.of(2026, 12, 5);
        service.history(d, d, null, null, null, "newest", 0, 20);
        verify(merchantRepo).findRiderHistory(eq(3L), any(), eq(true), any(), eq(LocalDateTime.of(2026, 12, 5, 0, 0)),
                eq(LocalDateTime.of(2026, 12, 6, 0, 0)), eq("%%"), any());
    }

    @Test
    void historyOnlyAsksForTerminalStatusesAndRejectsOthers() {
        when(merchantRepo.findRiderHistory(any(), any(), anyBoolean(), any(), any(), any(), any(), any())).thenReturn(noHistory());
        service.history(null, null, null, null, null, "newest", 0, 20);
        ArgumentCaptor<java.util.Collection<MerchantOrderStatus>> st = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(merchantRepo).findRiderHistory(eq(3L), st.capture(), anyBoolean(), any(), any(), any(), any(), any());
        assertEquals(java.util.Set.of(MerchantOrderStatus.DELIVERED, MerchantOrderStatus.CANCELLED, MerchantOrderStatus.EXPIRED,
                MerchantOrderStatus.REJECTED_BY_MERCHANT), java.util.Set.copyOf(st.getValue()));
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.history(null, null, MerchantOrderStatus.PICKED_UP, null, null, "newest", 0, 20)).getStatusCode().value());
    }

    @Test
    void historyAndSummaryRejectFromAfterToAndBadSortOrPayment() {
        LocalDate a = LocalDate.of(2026, 12, 5), b = LocalDate.of(2026, 12, 4);
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> service.history(a, b, null, null, null, "newest", 0, 20)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> service.summary(a, b, null)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> service.history(null, null, null, null, null, "oldest", 0, 20)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> service.summary(null, null, "CASH")).getStatusCode().value());
    }

    @Test
    void notAnApprovedRiderGets403OnHistoryAndSummary() {
        when(riders.requireRider(riderUser)).thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "no"));
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.history(null, null, null, null, null, "newest", 0, 20)).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.summary(null, null, null)).getStatusCode().value());
        verifyNoInteractions(merchantRepo);
    }

    @Test
    void historyMapsClosedAtFromDeliveredAtElseStatusChangedAt() {
        LocalDateTime t = LocalDateTime.of(2026, 12, 5, 10, 0);
        MerchantOrder delivered = deliveryAt(1, 5);
        delivered.setStatus(MerchantOrderStatus.DELIVERED);
        delivered.setDeliveredAt(t);
        delivered.setStatusChangedAt(t.plusMinutes(1));
        MerchantOrder cancelled = deliveryAt(1, 5);
        cancelled.setStatus(MerchantOrderStatus.CANCELLED);
        cancelled.setStatusChangedAt(t.minusDays(1));
        when(merchantRepo.findRiderHistory(any(), any(), anyBoolean(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(delivered, cancelled)));
        List<RiderHistoryItemDTO> out = service.history(null, null, null, null, null, "fee", 0, 20).getContent();
        assertEquals(t, out.get(0).closedAt());
        assertEquals(t.minusDays(1), out.get(1).closedAt());
        assertEquals(49, out.get(0).deliveryFee());
        assertEquals("Ana Store", out.get(0).merchantName());
    }

    @Test
    void summaryMapsTotalsAndUsesTheCallersRiderAndPaymentOnly() {
        MerchantOrderRepository.RiderTotals t = mock(MerchantOrderRepository.RiderTotals.class);
        when(t.getEarnings()).thenReturn(98L);
        when(t.getDelivered()).thenReturn(2L);
        when(t.getKm()).thenReturn(4.5);
        when(t.getCancelled()).thenReturn(1L);
        when(merchantRepo.riderTotals(eq(3L), any(), eq(false), eq(RiderPaymentMethod.ONLINE_PAYMENT), any(), any())).thenReturn(t);
        assertEquals(new RiderSummaryDTO(98, 2, 4.5, 1), service.summary(null, null, "ONLINE"));
    }
}
