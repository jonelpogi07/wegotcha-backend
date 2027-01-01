package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

/** The save hook and the two queries against a real database. */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class DeliveryProgressDbTest {
    @Autowired MerchantOrderRepository orders;
    @Autowired EntityManager em;
    @Autowired ApplicationEvents events;

    private <T> T saved(T entity) { em.persist(entity); return entity; }

    private User user(String name) {
        return saved(User.builder().email(name + "@progress.test").password("x").firstName(name).lastName("T").role(Role.USER).build());
    }

    @Test
    void acceptingAndLeavingBothMoveTheBar() {
        User client = user("pclient"), riderUser = user("prider");
        Merchant store = saved(Merchant.builder().owner(user("powner")).name("Nena").barangay("a").city("b").build());
        PartnerRider rider = saved(PartnerRider.builder().user(riderUser).vehicleType(RiderVehicleType.BICYCLE).validIdUrl("x").status(PartnerRiderStatus.APPROVED).build());
        MerchantOrder o = saved(MerchantOrder.builder().merchant(store).client(client).paymentMethod(RiderPaymentMethod.COD)
                .itemSubtotal(200.0).deliveryFee(39).dropoffLat(15.2).dropoffLng(120.5).dropoffLabel("Home")
                .status(MerchantOrderStatus.SEARCHING_RIDER).build());
        em.flush();

        assertEquals(1, orders.claim(o.getId(), rider, MerchantOrderStatus.PREPARING, null, ManilaTime.now()));
        events.clear();
        MerchantOrder claimed = orders.findById(o.getId()).orElseThrow();
        claimed.setUpdatedAt(ManilaTime.now());
        em.flush();
        assertTrue(events.stream(OrderSaved.OrderChanged.class).anyMatch(e -> e.orderId().equals(o.getId()) && e.formerRiderUserId() == null));

        em.clear();
        MerchantOrder read = orders.findForProgress(o.getId()).orElseThrow();
        em.clear(); // detached, as on the other thread
        assertEquals("Go to the store", DeliveryProgress.of(read, true, null).get("text"));
        assertEquals(riderUser.getId(), read.getRider().getUser().getId());
        assertEquals(1, orders.findActiveForProgress(riderUser.getId()).size());
        assertEquals(1, orders.findActiveForProgress(client.getId()).size());

        events.clear();
        RiderOrderReleaserImpl.returnToSearch(orders.findById(o.getId()).orElseThrow());
        em.flush();
        assertTrue(events.stream(OrderSaved.OrderChanged.class).anyMatch(e -> riderUser.getId().equals(e.formerRiderUserId())));
        em.clear();
        assertNull(orders.findForProgress(o.getId()).orElseThrow().getRider());
        assertEquals(0, orders.findActiveForProgress(riderUser.getId()).size());
    }
}
