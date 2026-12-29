package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.MerchantOrderController;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.MerchantOrderDTO;
import com.wegotcha.backend.dto.RiderJobDTO;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The order lists of the client, the store and the rider from a real database: picture, store and client. Everything is rolled back. */
@SpringBootTest
@Transactional
class OrderListsTest {
    @Autowired EntityManager em;
    @Autowired MerchantOrderController orders;
    @Autowired RiderJobFeedService feed;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName("T").role(Role.USER)
            .profileImage(first + ".jpg").phone("09" + UUID.randomUUID().toString().substring(0, 9)).idVerifiedAt(ManilaTime.now()).build());
    }

    private void as(User u) { SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(u.getEmail(), "x", "ROLE_USER")); }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private MerchantOrder order(Merchant store, User client, PartnerRider rider, MerchantOrderStatus status, Long... products) {
        List<OrderItem> items = new ArrayList<>();
        for (Long id : products) items.add(new OrderItem(id, "Food " + id, 1, 100.0, null));
        return save(MerchantOrder.builder().merchant(store).client(client).rider(rider).status(status).items(items).itemSubtotal(100.0)
            .feePercent(10).feeGigCoins(10).barangay("B").city("C").dropoffLat(15.0).dropoffLng(120.0).deliveryFee(40)
            .paymentMethod(RiderPaymentMethod.COD).searchStartedAt(ManilaTime.now()).statusChangedAt(ManilaTime.now()).build());
    }

    @Test
    void everyListHasThePictureAndTheOtherSide() {
        User client = user("Bea"), owner = user("Olive"), driver = user("Rico");
        Merchant store = save(Merchant.builder().owner(owner).name("Ana Store").bannerImage("store.jpg").barangay("B").city("C").lat(15.0).lng(120.0).build());
        PartnerRider rider = save(PartnerRider.builder().user(driver).status(PartnerRiderStatus.APPROVED).vehicleType(RiderVehicleType.values()[0])
            .validIdUrl("id.jpg").isAvailable(true).build());
        Long plain = save(MerchantProduct.builder().merchant(store).name("Rice").price(20.0).build()).getId();
        Long sisig = save(MerchantProduct.builder().merchant(store).name("Sisig").price(100.0).image("sisig.jpg").build()).getId();
        Long carried = order(store, client, rider, MerchantOrderStatus.PICKED_UP, plain, sisig).getId();
        Long open = order(store, client, null, MerchantOrderStatus.SEARCHING_RIDER, plain).getId();
        em.flush();
        em.clear();

        as(client);
        List<MerchantOrderDTO> mine = orders.mine(0, 20).getContent();
        as(owner);
        List<MerchantOrderDTO> incoming = orders.store(0, 20, null).getContent();
        for (List<MerchantOrderDTO> list : List.of(mine, incoming)) {
            MerchantOrderDTO a = list.stream().filter(o -> o.getId().equals(carried)).findFirst().orElseThrow();
            assertEquals("sisig.jpg", a.getPhoto(), "the first product with a picture");
            assertEquals("store.jpg", a.getMerchantImage());
            assertEquals("Bea.jpg", a.getClientAvatarUrl());
            assertNull(a.getClientPhone(), "only the rider gets the number");
            assertNull(list.stream().filter(o -> o.getId().equals(open)).findFirst().orElseThrow().getPhoto());
        }

        as(driver);
        RiderJobDTO job = feed.active().get(0);
        assertEquals("sisig.jpg", job.photo());
        assertEquals("store.jpg", job.merchantImage());
        assertEquals(client.getPhone(), orders.get(carried).getClientPhone());
        RiderJobDTO free = feed.available(null, null).stream().filter(j -> j.id().equals(open)).findFirst().orElseThrow();
        assertNull(free.photo());
        assertEquals("store.jpg", free.merchantImage());
    }
}
