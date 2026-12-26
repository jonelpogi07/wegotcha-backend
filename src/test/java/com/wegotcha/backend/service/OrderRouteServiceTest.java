package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.OrderRouteDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OrderRouteServiceTest {
    private final MerchantOrderRepository orderRepo = mock(MerchantOrderRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final HttpClient http = mock(HttpClient.class);
    private final OrderRouteService service = new OrderRouteService(orderRepo, currentUser, new ObjectMapper(), http, com.wegotcha.backend.support.TestStaff.none());

    private final User owner = User.builder().id(5L).role(Role.USER).build();
    private final User client = User.builder().id(9L).role(Role.USER).build();
    private final User riderUser = User.builder().id(31L).role(Role.USER).build();
    private final User stranger = User.builder().id(77L).role(Role.USER).build();
    private final Merchant merchant = Merchant.builder().id(1L).owner(owner).lat(14.50).lng(121.00).build();
    private final PartnerRider rider = PartnerRider.builder().id(3L).user(riderUser).lastLat(14.52).lastLng(121.02).build();
    private final MerchantOrder order = MerchantOrder.builder().id(50L).merchant(merchant).client(client).rider(rider)
        .dropoffLat(14.55).dropoffLng(121.05).status(MerchantOrderStatus.PREPARING).build();

    @SuppressWarnings("unchecked")
    private void osrm(double durationSec) throws Exception {
        HttpResponse<String> res = mock(HttpResponse.class);
        when(res.statusCode()).thenReturn(200);
        when(res.body()).thenAnswer(i -> "{\"code\":\"Ok\",\"routes\":[{\"duration\":" + durationSec
            + ",\"geometry\":{\"coordinates\":[[121.0,14.5],[121.01,14.51],[121.02,14.52]]}}]}");
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(res);
    }

    private OrderRouteDTO as(User u) {
        when(orderRepo.findById(50L)).thenReturn(Optional.of(order));
        when(currentUser.get()).thenReturn(u);
        return service.route(50L);
    }

    @Test void beforePickupHasBothLegsAndEtaIsTheSumRoundedUp() throws Exception {
        osrm(330); // 5.5 min per leg
        OrderRouteDTO r = as(client);
        assertEquals(3, r.toStore().size());
        assertArrayEquals(new double[]{14.5, 121.0}, r.toStore().get(0)); // [lat,lng], OSRM returns [lng,lat]
        assertEquals(3, r.toDropoff().size());
        assertFalse(r.estimated());
        assertEquals(11, r.etaMinutes());
    }

    @Test void afterPickupOnlyTheRiderToDropoffLeg() throws Exception {
        osrm(330);
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        OrderRouteDTO r = as(owner);
        assertNull(r.toStore());
        assertNotNull(r.toDropoff());
        assertEquals(6, r.etaMinutes());
    }

    @Test void noRiderLocationStartsAtTheStoreWithoutEta() throws Exception {
        osrm(300);
        rider.setLastLat(null);
        rider.setLastLng(null);
        OrderRouteDTO r = as(riderUser);
        assertNull(r.toStore());
        assertNotNull(r.toDropoff());
        assertNull(r.etaMinutes());
    }

    @Test void noRiderOrClosedOrderHasNoLines() throws Exception {
        order.setRider(null);
        order.setStatus(MerchantOrderStatus.SEARCHING_RIDER);
        OrderRouteDTO r = as(client);
        assertNull(r.toStore());
        assertNull(r.toDropoff());
        order.setRider(rider);
        order.setStatus(MerchantOrderStatus.DELIVERED);
        r = as(client);
        assertNull(r.toDropoff());
        verifyNoInteractions(http);
    }

    @Test void strangerIs403() {
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> as(stranger)).getStatusCode().value());
    }

    @Test void osrmDownDrawsNoStraightLineAndNoEta() throws Exception {
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new IOException("down"));
        OrderRouteDTO r = as(client);
        assertNull(r.toStore());
        assertNull(r.toDropoff());
        assertTrue(r.estimated());
        assertNull(r.etaMinutes());
    }

    @Test void aFailedRefetchKeepsTheLastRoadRoute() throws Exception {
        osrm(330);
        OrderRouteDTO first = as(client);
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new IOException("down"));
        rider.setLastLat(14.52 + 0.002); // ~220 m: the rider leg is looked up again and fails
        OrderRouteDTO r = as(client);
        assertEquals(first.toStore().size(), r.toStore().size()); // still the road line, not a 2-point straight line
        assertEquals(3, r.toDropoff().size());
        assertFalse(r.estimated());
    }

    @Test void riderJitterUnder150mReusesTheCacheButBiggerMovesRefetch() throws Exception {
        osrm(300);
        as(client);
        verify(http, times(2)).send(any(), any(HttpResponse.BodyHandler.class)); // rider->store + store->dropoff
        rider.setLastLat(14.52 + 0.0005); // ~55 m
        as(client);
        verify(http, times(2)).send(any(), any(HttpResponse.BodyHandler.class));
        rider.setLastLat(14.52 + 0.002); // ~220 m
        as(client);
        verify(http, times(3)).send(any(), any(HttpResponse.BodyHandler.class)); // store->dropoff stays cached
    }

    @Test void statusChangeToPickedUpFetchesTheNewLeg() throws Exception {
        osrm(300);
        as(client);
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        as(client);
        verify(http, times(3)).send(any(), any(HttpResponse.BodyHandler.class));
    }
}
