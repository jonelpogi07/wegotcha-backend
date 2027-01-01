package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

/** "New delivery job nearby" must not stay in the list once nobody can take the job. */
@SpringBootTest
@Transactional
class CloseRiderJobNoticesTest {
    @Autowired NotificationRepository notices;
    @Autowired EntityManager em;
    private Merchant store;
    private User client;

    private <T> T saved(T entity) { em.persist(entity); return entity; }

    private User user(String name) {
        return saved(User.builder().email(name + "@closejob.test").password("x").firstName(name).lastName("T").role(Role.USER).build());
    }

    private MerchantOrder order(MerchantOrderStatus status, PartnerRider rider) {
        return saved(MerchantOrder.builder().merchant(store).client(client).rider(rider).paymentMethod(RiderPaymentMethod.COD)
                .itemSubtotal(200.0).deliveryFee(39).dropoffLat(15.2).dropoffLng(120.5).dropoffLabel("Home").status(status).build());
    }

    private Notification notice(User to, MerchantOrder o) {
        return saved(Notification.builder().user(to).type("RIDER_JOB").title("New delivery job nearby").body("Nena · ₱39 fee")
                .link("/rider?order=" + o.getId()).eventKey("rider-job:DELIVERY:" + o.getId() + ":2027-01-01T10:00").build());
    }

    private String title(Notification n) { em.refresh(n); return n.getTitle(); }

    @Test
    void onlyJobsNobodyCanTakeAreClosed() {
        client = user("client");
        store = saved(Merchant.builder().owner(user("owner")).name("Nena").barangay("a").city("b").build());
        User mine = user("mine"), other = user("other");
        PartnerRider rider = saved(PartnerRider.builder().user(mine).vehicleType(RiderVehicleType.BICYCLE).validIdUrl("x").status(PartnerRiderStatus.APPROVED).build());
        MerchantOrder open = order(MerchantOrderStatus.SEARCHING_RIDER, null), cancelled = order(MerchantOrderStatus.CANCELLED, null),
                taken = order(MerchantOrderStatus.PREPARING, rider);
        Notification stillOpen = notice(other, open), gone = notice(other, cancelled), tookIt = notice(mine, taken), tooLate = notice(other, taken);
        Notification another = saved(Notification.builder().user(other).type("ORDER").title("Order cancelled").link("/rider").eventKey("order-cancelled:" + cancelled.getId()).build());
        em.flush();

        notices.closeRiderJobs();

        assertEquals("New delivery job nearby", title(stillOpen));
        assertEquals("Delivery job closed", title(gone));
        assertEquals("New delivery job nearby", title(tookIt), "the rider who has the job");
        assertEquals("Delivery job closed", title(tooLate));
        assertEquals("Order cancelled", title(another));
        assertEquals("Nena · ₱39 fee", gone.getBody());
    }
}
