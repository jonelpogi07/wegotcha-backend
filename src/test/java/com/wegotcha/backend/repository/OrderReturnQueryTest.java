package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.support.LocalDbTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The door wait, the Cash on delivery stop, a handed-back order, and the shorter answer time for a stay today. */
class OrderReturnQueryTest extends LocalDbTest {
    @Autowired UserRepository users;
    @Autowired MerchantRepository merchants;
    @Autowired PartnerRiderRepository riders;
    @Autowired MerchantOrderRepository orders;
    @Autowired JobPostRepository jobs;
    @Autowired StayBookingRepository stays;
    @Autowired jakarta.persistence.EntityManager em;

    private final LocalDateTime noon = LocalDateTime.of(2027, 1, 10, 12, 0);

    private User user(String name) {
        return users.saveAndFlush(User.builder().email(name + "@example.test").password("x").firstName(name).lastName("Cruz").gigCoins(0).build());
    }

    private MerchantOrder order(MerchantOrder.MerchantOrderBuilder b) {
        MerchantOrder o = orders.saveAndFlush(b.merchant(store()).build());
        em.clear();
        return o;
    }

    private Merchant store() {
        Merchant m = new Merchant();
        m.setOwner(user("owner" + System.nanoTime()));
        m.setName("Sisig");
        m.setBarangay("Anupul");
        m.setCity("Bamban");
        m.setLat(15.27);
        m.setLng(120.56);
        return merchants.saveAndFlush(m);
    }

    private PartnerRider rider() {
        PartnerRider r = new PartnerRider();
        r.setUser(user("rider" + System.nanoTime()));
        r.setVehicleType(RiderVehicleType.MOTORCYCLE);
        return riders.saveAndFlush(r);
    }

    @Test
    void theWaitCanBeMovedOrStoppedButNotOnceTheReturnStarted() {
        PartnerRider r = rider();
        MerchantOrder o = order(MerchantOrder.builder().client(user("client")).rider(r).status(MerchantOrderStatus.PICKED_UP).waitStartedAt(noon).waitSeenAt(noon));
        assertEquals(1, orders.findWaiting(r.getId()).size());
        assertEquals(1, orders.updateWait(o.getId(), noon, noon.plusMinutes(1)));
        assertEquals(1, orders.updateWait(o.getId(), null, null));
        em.clear();
        assertNull(orders.findById(o.getId()).orElseThrow().getWaitStartedAt());
        assertTrue(orders.findWaiting(r.getId()).isEmpty());

        MerchantOrder back = order(MerchantOrder.builder().client(user("client2")).rider(r).status(MerchantOrderStatus.PICKED_UP).waitStartedAt(noon).returnStartedAt(noon.plusMinutes(15)));
        assertEquals(0, orders.updateWait(back.getId(), null, null));
    }

    @Test
    void aHandedBackOrderGoesOnWhereItStopped() {
        MerchantOrder o = order(MerchantOrder.builder().client(user("client")).status(MerchantOrderStatus.SEARCHING_RIDER).resumeStatus(MerchantOrderStatus.PREPARING));
        PartnerRider r = rider();
        assertEquals(1, orders.claim(o.getId(), r, MerchantOrderStatus.PREPARING, null, noon));
        MerchantOrder now = orders.findById(o.getId()).orElseThrow();
        assertEquals(MerchantOrderStatus.PREPARING, now.getStatus());
        assertNull(now.getResumeStatus());
        assertEquals(0, orders.claim(o.getId(), r, MerchantOrderStatus.PREPARING, null, noon));
    }

    @Test
    void onlyACashReturnStopsCashOnDelivery() {
        User client = user("client");
        order(MerchantOrder.builder().client(client).status(MerchantOrderStatus.CANCELLED).paymentMethod(RiderPaymentMethod.ONLINE_PAYMENT).returnedAt(noon));
        assertNull(orders.lastCashReturn(client.getId(), noon.minusMonths(6)));
        order(MerchantOrder.builder().client(client).status(MerchantOrderStatus.CANCELLED).paymentMethod(RiderPaymentMethod.COD).returnedAt(noon));
        assertEquals(noon, orders.lastCashReturn(client.getId(), noon.minusMonths(6)));
        assertNull(orders.lastCashReturn(client.getId(), noon));
    }

    @Test
    void workClosesByItselfUnlessTheClientSaidItIsNotFinished() {
        User client = user("client");
        LocalDateTime cutoff = noon;
        Long due = gig(client, cutoff.minusHours(1), null), said = gig(client, cutoff.minusHours(1), cutoff.plusHours(1)), fresh = gig(client, cutoff.plusHours(1), null);
        List<Long> ids = jobs.findDueForAutoCompleteIds(cutoff, cutoff);
        assertTrue(ids.contains(due));
        assertFalse(ids.contains(said) || ids.contains(fresh));
        assertDoesNotThrow(() -> jobs.findOpenGigsWithFee(client.getId(), 0L));
    }

    private Long gig(User client, LocalDateTime arrivedAt, LocalDateTime notFinishedAt) {
        return jobs.saveAndFlush(JobPost.builder().title("Clean").description("Clean").category(JobCategory.CLEANING).poster(client).barangay("Anupul")
            .city("Bamban").amount(100.0).status(JobStatus.IN_PROGRESS).acceptedApplicationId(1L).arrivedAt(arrivedAt).notFinishedAt(notFinishedAt).build()).getId();
    }

    @Test
    void theStayExpiryQueryRuns() {
        assertDoesNotThrow(() -> stays.findExpiredPendingIds(noon.minusDays(1), noon.minusHours(2), LocalDate.of(2027, 1, 10)));
    }
}
