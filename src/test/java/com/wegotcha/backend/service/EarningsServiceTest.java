package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.EarningsDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the earnings SQL against the real database. Everything is rolled back. */
@SpringBootTest
@Transactional
class EarningsServiceTest {
    private static final LocalDate FROM = LocalDate.of(2026, 11, 1), TO = LocalDate.of(2026, 11, 30);
    private static final LocalDateTime IN = TO.atTime(23, 59), BEFORE = LocalDate.of(2026, 10, 20).atTime(9, 0);

    @Autowired EarningsService service;
    @Autowired EntityManager db;
    @Autowired MerchantOrderRepository orders;
    private User earner, rider, customer;
    private Property property;
    private RoomType room;
    private Merchant store;
    private PartnerRider partnerRider;

    @BeforeEach
    void people() {
        earner = user("Nica"); rider = user("Rico"); customer = user("Ana");
        property = save(Property.builder().owner(earner).name("Inn").type(PropertyType.HOTEL).barangay("a").city("b").checkInTime(LocalTime.of(14, 0)).build());
        room = save(RoomType.builder().property(property).name("Deluxe").pricePerNight(1000.0).maxGuests(2).unitCount(5).build());
        store = save(Merchant.builder().owner(earner).name("Bakery").categories(new LinkedHashSet<>(Set.of(MerchantCategory.values()[0]))).barangay("a").city("b").build());
        partnerRider = save(PartnerRider.builder().user(rider).vehicleType(RiderVehicleType.MOTORCYCLE).validIdUrl("x").status(PartnerRiderStatus.APPROVED).build());
    }

    @Test
    void everyKindOfWorkIsCountedByItsOwnRule() {
        stay(StayStatus.COMPLETED, IN);
        order(MerchantOrderStatus.DELIVERED, IN);
        job(GigSourceType.SERVICE, JobStatus.COMPLETED, IN, true);
        JobPost gig = job(GigSourceType.STANDARD, JobStatus.COMPLETED, IN, true);
        gig.setTargetGigsterId(earner.getId()); // booked directly and accepted: still one gig
        fee(earner, gig, TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING, -25);
        fee(customer, gig, TransactionType.COMPLETION_DEDUCTION_MERCHANT, -99); // somebody else's fee on the same gig

        var kinds = kinds(earner);
        assertKind(kinds.get("STAY"), 1, 2200, 200);
        assertKind(kinds.get("STORE"), 1, 550, 50); // the delivery fee is the rider's
        assertKind(kinds.get("SERVICE"), 1, 880, 80);
        assertKind(kinds.get("GIG"), 1, 800, 25);
        assertEquals(4, kinds.size());
        assertEquals("Inn · Deluxe", all(earner, "STAY").get(0).title());

        assertKind(kinds(rider).get("DELIVERY"), 1, 70, 0);
        assertEquals(Set.of("DELIVERY"), kinds(rider).keySet());
        assertTrue(kinds(customer).isEmpty());
        assertEquals(0, service.ledger(customer.getId(), null, null, null, 0, 20).getTotalElements());
    }

    @Test
    void downpaymentsOfStaysThatDidNotHappen() {
        StayBooking kept = stay(StayStatus.NO_SHOW, IN);
        kept.setPaymentConfirmedAt(IN); kept.setDownpaymentAmount(660.0); kept.setDownpaymentRefund(0.0);
        StayBooking owed = stay(StayStatus.CANCELLED, IN);
        owed.setPaymentConfirmedAt(IN); owed.setDownpaymentAmount(660.0); owed.setDownpaymentRefund(660.0);
        StayBooking denied = stay(StayStatus.CANCELLED, IN);
        denied.setPaymentReference("123"); denied.setDownpaymentAmount(660.0);
        stay(StayStatus.CANCELLED, IN);
        stay(StayStatus.NO_SHOW, IN);

        var k = kinds(earner).get("STAY");
        assertKind(k, 0, 660, 0);
        assertEquals(660, k.toReturn());
        assertEquals(5, k.notDone());
        assertEquals(List.of("CANCELLED", "DISPUTED", "DOWNPAYMENT_KEPT", "NO_SHOW", "REFUND_DUE"),
            all(earner, null).stream().map(EarningsDTO.Entry::state).sorted().toList());
    }

    @Test
    void onlyCancelledWorkYouWereHiredForIsListed() {
        job(GigSourceType.STANDARD, JobStatus.CANCELLED, IN, true);
        job(GigSourceType.STANDARD, JobStatus.CANCELLED, IN, false);
        assertEquals(1, all(earner, "GIG").size());
        assertKind(kinds(earner).get("GIG"), 0, 0, 0);
    }

    @Test
    void theLastDayCountsAndThePeriodBeforeIsCompared() {
        stay(StayStatus.COMPLETED, IN);
        stay(StayStatus.COMPLETED, BEFORE);
        stay(StayStatus.COMPLETED, TO.plusDays(1).atStartOfDay());
        var month = service.summary(id(earner), FROM, TO);
        assertTrue(month.compared());
        assertEquals(1, month.kinds().get(0).jobs());
        assertEquals(2000, month.kinds().get(0).previousKept());
        var ever = service.summary(id(earner), null, null);
        assertFalse(ever.compared());
        assertThrows(ResponseStatusException.class, () -> service.summary(earner.getId(), TO, FROM));
        assertThrows(ResponseStatusException.class, () -> service.ledger(earner.getId(), null, null, "NOPE", 0, 20));
    }

    @Test
    void theLedgerAddsUpToTheTotalsAcrossPages() {
        for (int i = 0; i < 5; i++) {
            stay(StayStatus.COMPLETED, IN); order(MerchantOrderStatus.DELIVERED, IN); // same second: paging must not repeat or skip
            job(GigSourceType.SERVICE, JobStatus.COMPLETED, IN, true);
        }
        order(MerchantOrderStatus.CANCELLED, IN);
        var rows = all(earner, null);
        assertEquals(16, rows.size());
        assertEquals(16, rows.stream().map(e -> e.kind() + e.id()).distinct().count());
        for (var k : kinds(earner).values()) {
            var mine = all(earner, k.kind());
            assertEquals(k.paid(), mine.stream().mapToDouble(EarningsDTO.Entry::paid).sum(), 0.001);
            assertEquals(k.fees(), mine.stream().mapToDouble(EarningsDTO.Entry::fee).sum(), 0.001);
        }
        var history = orders.riderTotals(partnerRider.getId(), EnumSet.of(MerchantOrderStatus.DELIVERED, MerchantOrderStatus.CANCELLED), true,
            RiderPaymentMethod.COD, FROM.atStartOfDay(), TO.plusDays(1).atStartOfDay());
        assertEquals(history.getEarnings().doubleValue(), kinds(rider).get("DELIVERY").paid()); // same as the rider's own summary
        assertEquals("Ana Cruz", rows.get(0).person());
    }

    @Test
    void theScheduleSaysWhoseTurnItIs() {
        stay(StayStatus.PENDING, IN);
        StayBooking countered = stay(StayStatus.PENDING, IN);
        countered.setCounterParty(StayCounterParty.OWNER); countered.setCounterTotal(1700.0);
        stay(StayStatus.AWAITING_PAYMENT, IN);
        StayBooking sent = stay(StayStatus.AWAITING_PAYMENT, IN);
        sent.setPaymentSubmittedAt(IN); sent.setDownpaymentAmount(660.0);
        stay(StayStatus.CONFIRMED, IN);
        stay(StayStatus.CHECKED_IN, IN);
        stay(StayStatus.COMPLETED, IN);
        order(MerchantOrderStatus.PENDING_MERCHANT, IN).setRider(null);
        order(MerchantOrderStatus.READY_FOR_PICKUP, IN);
        request(GigSourceType.SERVICE, null);
        request(GigSourceType.STANDARD, OfferStatus.PENDING_POSTER);
        job(GigSourceType.STANDARD, JobStatus.IN_PROGRESS, IN, true);

        db.flush();
        var events = service.schedule(earner.getId());
        assertEquals(List.of("CHECK_IN", "CHECK_OUT", "CHECK_OUT", "DOWNPAYMENT_CHECK!", "DOWNPAYMENT_WAIT", "JOB_BOOKED", "JOB_REQUEST!", "JOB_WAIT",
                "ORDER_PENDING_MERCHANT!", "ORDER_READY_FOR_PICKUP", "STAY_REQUEST!", "STAY_WAIT"),
            events.stream().map(e -> e.event() + (e.needsAnswer() ? "!" : "")).sorted().toList());
        assertTrue(events.get(0).needsAnswer());
        assertEquals(660, amount(events, "DOWNPAYMENT_CHECK")); // what to look for in GCash, not the whole stay
        assertEquals(1700, amount(events, "STAY_WAIT"));
        assertEquals(2200, amount(events, "STAY_REQUEST"));
        assertEquals(880, service.schedule(earner.getId()).stream().filter(e -> e.kind().equals("SERVICE")).findFirst().orElseThrow().amount());
        var in = events.stream().filter(e -> e.event().equals("CHECK_IN")).findFirst().orElseThrow();
        assertEquals(LocalTime.of(14, 0), in.time());
        assertEquals("Deluxe · 2 nights", in.detail());
        assertEquals(List.of("DELIVERY_READY_FOR_PICKUP"), service.schedule(rider.getId()).stream().map(EarningsDTO.Event::event).toList());
        assertEquals("Bakery to a", service.schedule(rider.getId()).get(0).detail());
        MerchantOrder pinOnly = orders.findAll().stream().filter(o -> partnerRider.equals(o.getRider()) && o.getStatus() == MerchantOrderStatus.READY_FOR_PICKUP).findFirst().orElseThrow();
        pinOnly.setBarangay(""); pinOnly.setLandmark("Green gate"); orders.saveAndFlush(pinOnly);
        assertEquals("Bakery to Green gate", service.schedule(rider.getId()).get(0).detail());
        pinOnly.setLandmark(null); orders.saveAndFlush(pinOnly);
        assertEquals("Bakery", service.schedule(rider.getId()).get(0).detail());
        assertTrue(service.schedule(customer.getId()).isEmpty());
    }

    private static double amount(List<EarningsDTO.Event> events, String event) {
        return events.stream().filter(e -> e.event().equals(event)).findFirst().orElseThrow().amount();
    }

    // ---- made-up work ----

    private <X> X save(X x) { db.persist(x); return x; }
    private Long id(User u) { db.flush(); return u.getId(); }

    private User user(String name) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(name).lastName("Cruz").gigCoins(0).build());
    }

    private StayBooking stay(StayStatus status, LocalDateTime at) {
        LocalDate in = ManilaTime.today().plusDays(3);
        return save(StayBooking.builder().guest(customer).property(property).roomType(room).quantity(1).guests(1).checkIn(in).checkOut(in.plusDays(2))
            .paymentMethod(PaymentMethod.CASH).totalPrice(2000.0).serviceFee(200.0).originalTotal(2000.0).status(status)
            .completedAt(status == StayStatus.COMPLETED ? at : null).cancelledAt(status == StayStatus.CANCELLED ? at : null).updatedAt(at).build());
    }

    private MerchantOrder order(MerchantOrderStatus status, LocalDateTime at) {
        return save(MerchantOrder.builder().merchant(store).client(customer).rider(partnerRider).itemSubtotal(500.0).feePercent(10).feeGigCoins(50).serviceFee(50.0)
            .barangay("a").city("b").dropoffLat(15.0).dropoffLng(120.0).paymentMethod(RiderPaymentMethod.COD).distanceKm(2.0).deliveryFee(70)
            .status(status).statusChangedAt(at).deliveredAt(status == MerchantOrderStatus.DELIVERED ? at : null).build());
    }

    private JobPost job(GigSourceType source, JobStatus status, LocalDateTime at, boolean hired) {
        JobPost j = save(JobPost.builder().title("Work").poster(customer).amount(800.0).compensationType(CompensationType.FIXED).sourceType(source)
            .platformFee(source == GigSourceType.SERVICE ? 80.0 : 0.0).barangay("a").city("b").status(status).completedAt(at).cancelledAt(at).build());
        Application a = save(Application.builder().job(j).applicant(earner).status(hired ? ApplicationStatus.ACCEPTED : ApplicationStatus.PENDING).build());
        if (hired) j.setAcceptedApplicationId(a.getId());
        return j;
    }

    private void request(GigSourceType source, OfferStatus offer) {
        JobPost j = save(JobPost.builder().title("Ask").poster(customer).amount(800.0).sourceType(source).platformFee(source == GigSourceType.SERVICE ? 80.0 : 0.0).barangay("a").city("b").status(JobStatus.OPEN).build());
        save(Application.builder().job(j).applicant(earner).status(ApplicationStatus.INVITED).offerStatus(offer).build());
    }

    private void fee(User who, JobPost job, TransactionType type, int amount) {
        save(GigCoinTransaction.builder().user(who).job(job).type(type).amount(amount).balanceAfter(0).build());
    }

    private Map<String, EarningsDTO.Kind> kinds(User u) {
        db.flush();
        Map<String, EarningsDTO.Kind> out = new TreeMap<>();
        service.summary(u.getId(), FROM, TO).kinds().forEach(k -> out.put(k.kind(), k));
        return out;
    }

    private List<EarningsDTO.Entry> all(User u, String kind) {
        db.flush();
        List<EarningsDTO.Entry> out = new ArrayList<>();
        for (int page = 0; ; page++) {
            var p = service.ledger(u.getId(), FROM, TO, kind, page, 3);
            out.addAll(p.getContent());
            if (!p.hasNext()) return out;
        }
    }

    private static void assertKind(EarningsDTO.Kind k, long jobs, double paid, double fees) {
        assertNotNull(k);
        assertEquals(jobs, k.jobs());
        assertEquals(paid, k.paid());
        assertEquals(fees, k.fees());
        assertEquals(paid - fees, k.kept());
    }
}
