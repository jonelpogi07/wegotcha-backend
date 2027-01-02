package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.AdminController;
import com.wegotcha.backend.controller.ApplicationController;
import com.wegotcha.backend.controller.JobController;
import com.wegotcha.backend.controller.MerchantController;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The rules of docs/superpowers/specs/2027-01-03-business-gap-fixes-2-design.md on a real database. */
@SpringBootTest
@Transactional
@org.springframework.context.annotation.Import(BusinessGaps2Test.Events.class)
class BusinessGaps2Test {
    @Autowired EntityManager em;
    @Autowired JobController jobs;
    @Autowired ApplicationController applications;
    @Autowired MerchantController merchants;
    @Autowired AdminController admin;
    @Autowired GigHappenedService happened;
    @Autowired GigAutoCompleteService autoComplete;
    @Autowired GigCoinLedgerService ledger;
    @Autowired OpenFees fees;
    @Autowired OwedFeeRepository owed;
    @Autowired SuspensionService suspensions;
    @Autowired RiderDropRules drops;
    @Autowired StayBookingRepository stays;
    @Autowired StayLifecycleService stayLife;
    @Autowired JobPostRepository jobRepo;

    @Autowired MerchantOrderService orders;
    @Autowired MerchantOrderRepository orderRepo;
    @Autowired RiderOrderTimeoutService timeouts;
    @Autowired StrikeService strikes;
    @Autowired JobCompletionService completion;
    @Autowired CodPolicy cod;
    @Autowired Events events;

    private final LocalDateTime noon = ManilaTime.today().atTime(12, 0);
    private User client, worker, owner;
    private JobPost gig;
    private Application hired;
    private Merchant store;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName("T").role(Role.USER)
            .phone("09" + UUID.randomUUID().toString().substring(0, 9)).idVerifiedAt(ManilaTime.now()).enabled(true)
            .gcashAccountName("A").gcashNumber("09171234567").gcashQrUrl("https://x.test/qr").gigCoins(1000).build());
    }

    private void as(User u) {
        em.flush();
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(u.getEmail(), "x", u.getRole() == Role.ADMIN ? "ROLE_ADMIN" : "ROLE_USER"));
    }

    private static int refused(org.junit.jupiter.api.function.Executable e) {
        return assertThrows(ResponseStatusException.class, e).getStatusCode().value();
    }

    private int coins(User u) { em.flush(); em.refresh(u); return u.getGigCoins(); }

    private JobPost gig(User poster, JobStatus status) {
        return save(JobPost.builder().poster(poster).title("Clean").description("Clean the house").category(JobCategory.CLEANING).amount(500.0)
            .timing(JobTiming.SCHEDULED).scheduledAt(noon.minusDays(2)).compensationType(CompensationType.FIXED).status(status).barangay("B").city("C").gigsterFee(50).build());
    }

    @BeforeEach
    void people() {
        client = user("Client"); worker = user("Worker"); owner = user("Owner");
        gig = gig(client, JobStatus.IN_PROGRESS);
        hired = save(Application.builder().job(gig).applicant(worker).status(ApplicationStatus.ACCEPTED).build());
        gig.setAcceptedApplicationId(hired.getId());
        store = save(Merchant.builder().owner(owner).name("Store").barangay("B").city("C").lat(15.2).lng(120.5).isOpen(true).open24Hours(true).isVerified(true).isActive(true).build());
        em.flush();
    }

    @AfterEach
    void out() { SecurityContextHolder.clearContext(); }

    private void says(User u, boolean yes) {
        as(u);
        jobs.happened(gig.getId(), new JobController.HappenedRequest(yes, null));
        em.flush();
    }

    private MerchantOrder order(MerchantOrderStatus status) {
        return save(MerchantOrder.builder().merchant(store).client(worker).status(status).itemSubtotal(200.0).deliveryFee(39)
            .paymentMethod(RiderPaymentMethod.COD).dropoffLat(15.2).dropoffLng(120.5).dropoffLabel("Home").searchStartedAt(ManilaTime.now()).build());
    }

    private Property inn;

    private StayBooking stay(int from, int to) {
        if (inn == null) inn = save(Property.builder().owner(owner).name("Inn").type(PropertyType.values()[0]).city("C").barangay("B").isVerified(true).isActive(true).build());
        RoomType room = save(RoomType.builder().property(inn).name("Room").pricePerNight(500.0).maxGuests(2).unitCount(1).isActive(true).build());
        return save(StayBooking.builder().property(inn).roomType(room).guest(worker).quantity(1).guests(1).paymentMethod(PaymentMethod.CASH).originalTotal(1000.0).status(StayStatus.CONFIRMED).totalPrice(1000.0)
            .checkIn(ManilaTime.today().plusDays(from)).checkOut(ManilaTime.today().plusDays(to)).build());
    }

    /** Collects what the admins are told. */
    @org.springframework.boot.test.context.TestComponent
    static class Events {
        final List<AdminAlerts.Alert> alerts = new java.util.ArrayList<>();
        @org.springframework.context.event.EventListener
        void on(AdminAlerts.Alert a) { alerts.add(a); }
        void add(Object a) { alerts.add((AdminAlerts.Alert) a); }
        boolean told(String keyStart) { return alerts.stream().anyMatch(a -> a.key().startsWith(keyStart)); }
    }

    private com.wegotcha.backend.dto.CancelStayRequest why(String reason) {
        var r = new com.wegotcha.backend.dto.CancelStayRequest();
        r.setReason(reason);
        return r;
    }

    private User admin() {
        User boss = user("Boss");
        boss.setRole(Role.ADMIN);
        return boss;
    }

    private PartnerRider rider(String name) {
        return save(PartnerRider.builder().user(user(name)).vehicleType(RiderVehicleType.MOTORCYCLE).status(PartnerRiderStatus.APPROVED).build());
    }

    private void hourly() { gig.setCompensationType(CompensationType.HOURLY); }

    // Rules 1, 2: ending a gig after its start with the code unused

    @Test
    void cancellingAfterTheStartNeedsAReasonAndCountsForBoth() {
        as(client);
        assertEquals(400, refused(() -> jobs.cancel(gig.getId(), why(" "))));
        jobs.cancel(gig.getId(), why("He never came"));
        em.flush();
        assertNotNull(gig.getCodeUnusedAt());
        LocalDateTime since = ManilaTime.now().minusDays(30);
        assertEquals(1, jobRepo.countCodeUnused(worker.getId(), since));
        assertEquals(1, jobRepo.countCodeUnusedByPoster(client.getId(), since));
        assertEquals(409, refused(() -> jobs.reportNoShow(gig.getId(), null))); // the one who cancelled can't report
        as(worker);
        applications.reportNoShow(hired.getId(), null);
    }

    @Test
    void anOldAppThatSendsANullReasonStillWorks() {
        as(worker);
        applications.cancel(hired.getId(), why(null));
        assertEquals(JobStatus.CANCELLED, gig.getStatus());
        assertNotNull(gig.getCodeUnusedAt());
    }

    @Test
    void cancellingBeforeTheStartCountsForNobodyAndOldCancelsCannotBeReported() {
        gig.setScheduledAt(ManilaTime.now().plusDays(1));
        as(client);
        jobs.cancel(gig.getId(), null);
        assertNull(gig.getCodeUnusedAt());
        gig.setCancelledAt(ManilaTime.now().minusDays(8));
        as(worker);
        assertEquals(409, refused(() -> applications.reportNoShow(hired.getId(), null)));
    }

    // Rule 5 and 4: hours, and work that was not paid

    @Test
    void anHourlyGigNeverClosesWithoutHours() {
        hourly();
        gig.setArrivedAt(ManilaTime.now().minusDays(4));
        gig.setWorkerDoneAt(ManilaTime.now().minusDays(2));
        em.flush();
        autoComplete.closeDue();
        assertEquals(JobStatus.IN_PROGRESS, gig.getStatus());
        assertNotNull(gig.getHoursAskedAt());
        assertNull(gig.getFlaggedAt());
        assertEquals(400, refused(() -> completion.complete(gig, null)));
        gig.setHoursAskedAt(ManilaTime.now().minusDays(2));
        em.flush();
        autoComplete.closeDue();
        assertEquals(JobPost.HOURS_CHECK, gig.getFlagReason());
        assertEquals(400, refused(() -> happened.settle(gig, true, null)));
        happened.settle(gig, true, 3.0);
        assertEquals(JobStatus.COMPLETED, gig.getStatus());
        assertEquals(3.0, gig.getHoursWorked());
        assertNull(gig.getFlaggedAt());
    }

    @Test
    void theClientMustWriteHours() {
        hourly();
        gig.setArrivedAt(ManilaTime.now().minusHours(5));
        as(client);
        assertEquals(400, refused(() -> jobs.complete(gig.getId(), null)));
        jobs.complete(gig.getId(), new com.wegotcha.backend.dto.CompleteGigRequest(4.0));
        assertEquals(JobStatus.COMPLETED, gig.getStatus());
    }

    @Test
    void aWorkerWhoWasNotPaidStopsTheCloseAndPaysNoFee() {
        hourly(); // no hours written: admin can still settle it
        gig.setArrivedAt(ManilaTime.now().minusDays(4));
        gig.setWorkerDoneAt(ManilaTime.now().minusDays(2));
        as(worker);
        applications.reportNotPaid(hired.getId(), new com.wegotcha.backend.dto.NoShowReportRequest(null, "No pay"));
        em.flush();
        assertEquals(409, refused(() -> applications.reportNotPaid(hired.getId(), null)));
        autoComplete.closeDue();
        assertEquals(JobStatus.IN_PROGRESS, gig.getStatus());
        as(client);
        assertEquals(409, refused(() -> jobs.complete(gig.getId(), new com.wegotcha.backend.dto.CompleteGigRequest(2.0))));
        gig.setHoursWorked(null);
        confirm();
        assertEquals(JobStatus.COMPLETED, gig.getStatus());
        assertEquals(1000, coins(worker));
    }

    @Test
    void aFeeAlreadyTakenComesBackOnce() {
        gig.setArrivedAt(ManilaTime.now().minusDays(1));
        completion.complete(gig, null);
        assertEquals(950, coins(worker));
        as(worker);
        applications.reportNotPaid(hired.getId(), null);
        confirm();
        assertEquals(1000, coins(worker));
        completion.closeUnpaid(gig);
        assertEquals(1000, coins(worker));
    }

    private void confirm() {
        em.flush();
        Report r = em.createQuery("FROM Report r WHERE r.job.id = :id AND r.reason = :why", Report.class)
            .setParameter("id", gig.getId()).setParameter("why", ReportService.NOT_PAID).getSingleResult();
        strikes.confirm(r);
        em.flush();
    }

    // Rule 6

    @Test
    void anEndedGigLeavesTheAdminList() {
        gig.flag(JobPost.SUSPENDED);
        gig.setStatus(JobStatus.CANCELLED);
        assertNull(gig.getFlaggedAt());
    }

    // Rule 11: lowest price

    @Test
    void anOfferCannotGoUnderTheLowestPrice() {
        JobPost open = gig(client, JobStatus.OPEN);
        open.setScheduledAt(ManilaTime.now().plusDays(2));
        open.setIsScreened(true);
        Application a = save(Application.builder().job(open).applicant(worker).status(ApplicationStatus.PENDING).build());
        a.propose(com.wegotcha.backend.domain.OfferEntry.Party.APPLICANT, 600.0, null);
        as(client);
        var low = new com.wegotcha.backend.dto.OfferActionRequest(a.activeOfferId(), 1.0, null);
        assertEquals(400, refused(() -> applications.counterOffer(a.getId(), low)));
    }

    // Rules 7, 8, 12, 15: orders

    private MerchantOrder ready(PartnerRider r) {
        MerchantOrder o = order(MerchantOrderStatus.READY_FOR_PICKUP);
        o.setRider(r);
        em.flush();
        return o;
    }

    @Test
    void theStoreGetsAnotherRiderOnlyAfterReportingTheFirst() {
        PartnerRider first = rider("First");
        MerchantOrder o = ready(first);
        o.setRiderFeePaidAt(ManilaTime.now());
        as(owner);
        assertEquals(409, refused(() -> orders.replaceRider(o.getId())));
        as(worker);
        assertEquals(403, refused(() -> orders.replaceRider(o.getId())));
        o.setFlaggedAt(ManilaTime.now());
        o.setFlagReason("RIDER_NOT_THERE");
        as(owner);
        orders.replaceRider(o.getId());
        em.flush();
        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, o.getStatus());
        assertEquals(MerchantOrderStatus.READY_FOR_PICKUP, o.getResumeStatus());
        assertNull(o.getRider());
        assertNull(o.getFlaggedAt());
        assertNull(o.getRiderFeePaidAt()); // the next rider needs it too
        assertEquals(403, refused(() -> drops.requireMayTake(first.getUser().getId(), o.getId())));
    }

    @Test
    void anAdminReplacesARiderUntilTheFoodIsPickedUp() {
        User boss = admin();
        MerchantOrder o = ready(rider("Slow")), gone = ready(rider("Fast")), paying = ready(rider("Wait"));
        gone.setStatus(MerchantOrderStatus.PICKED_UP);
        paying.setStatus(MerchantOrderStatus.PENDING_PAYMENT);
        paying.setPaymentSubmittedAt(ManilaTime.now());
        as(boss);
        orders.replaceRider(o.getId());
        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, o.getStatus());
        assertEquals(409, refused(() -> orders.replaceRider(gone.getId())));
        assertEquals(409, refused(() -> orders.replaceRider(paying.getId())));
    }

    private MerchantOrder undelivered(RiderPaymentMethod paid, String reason) {
        MerchantOrder o = ready(rider("R"));
        o.setStatus(MerchantOrderStatus.PICKED_UP);
        o.setPaymentMethod(paid);
        o.setFlaggedAt(ManilaTime.now());
        o.setFlagReason(reason);
        return o;
    }

    @Test
    void aPaidOrderClosedAsNotDeliveredWaitsForItsRefund() {
        MerchantOrder paid = undelivered(RiderPaymentMethod.ONLINE_PAYMENT, "CLIENT_NOT_RECEIVED"), away = undelivered(RiderPaymentMethod.ONLINE_PAYMENT, "CLIENT_NOT_THERE");
        as(admin());
        orders.closeUndelivered(paid.getId());
        orders.closeUndelivered(away.getId());
        assertNotNull(paid.getFlaggedAt());
        assertEquals("PAID_CANCELLED", paid.getFlagReason());
        assertNull(away.getFlaggedAt());
        assertEquals("CLIENT_NOT_THERE", away.getFlagReason());
    }

    @Test
    void aCashOrderLostBecauseTheClientWasAwayStopsCash() {
        MerchantOrder away = undelivered(RiderPaymentMethod.COD, "CLIENT_NOT_THERE"), plain = undelivered(RiderPaymentMethod.COD, "CLIENT_NOT_THERE");
        LocalDateTime since = ManilaTime.now().minusMonths(6);
        as(admin());
        orders.cancelByAdmin(plain.getId(), "Mistake");
        em.flush();
        assertNull(orderRepo.lastCashReturn(worker.getId(), since));
        orders.closeUndelivered(away.getId());
        em.flush();
        assertNotNull(orderRepo.lastCashReturn(worker.getId(), since));
        assertTrue(cod.status(worker, 100).getMessage().startsWith("Cash on delivery is off until"));
    }

    @Test
    void threeUnpaidOrdersAreToldToTheAdmin() {
        for (int i = 0; i < 3; i++) {
            MerchantOrder o = order(MerchantOrderStatus.CANCELLED);
            o.setDeclineReason("The order was not paid in time.");
            o.setStatusChangedAt(ManilaTime.now());
        }
        em.flush();
        assertEquals(3, orderRepo.countCancelledFor(worker.getId(), "The order was not paid in time.", ManilaTime.now().minusDays(30)));
    }

    // Rules 3, 9, 10, 12: stays

    @Test
    void aHostCannotCancelAfterTheCheckInDay() {
        StayBooking late = stay(-1, 2);
        assertEquals(409, refused(() -> stayLife.cancel(owner, late.getId(), "Full")));
        for (int i = 0; i < 3; i++) stayLife.cancel(owner, stay(3, 5).getId(), "Full");
        assertEquals(3, stays.countHostCancelled(owner.getId(), ManilaTime.now().minusDays(30)));
        assertTrue(events.told("host-cancelled:" + owner.getId()));
    }

    @Test
    void threeNoShowsOfAGuestAreToldToTheAdmin() {
        for (int i = 0; i < 3; i++) stayLife.noShow(owner, stay(-1, 2).getId());
        assertTrue(events.told("guest-no-show:" + worker.getId()));
        assertTrue(events.told("no-guest:" + owner.getId()));
    }

    @Test
    void aDownpaymentRefusedTwiceClosesTheStayAndAsksTheAdmin() {
        StayBooking b = stay(3, 5);
        b.setStatus(StayStatus.AWAITING_PAYMENT);
        b.setDownpaymentPercent(30);
        b.setDownpaymentAmount(300.0);
        b.setPaymentDeadline(ManilaTime.now().plusHours(5));
        String photo = "https://res.cloudinary.com/x/image/upload/a.jpg";
        for (String ref : List.of("FIRST1", "SECOND2")) {
            b.setPaymentReference(ref);
            b.setPaymentProofUrl(photo);
            b.setPaymentSubmittedAt(ManilaTime.now());
            stayLife.downpaymentNotReceived(owner, b.getId());
            em.flush();
            assertEquals(ref.equals("FIRST1") ? StayStatus.AWAITING_PAYMENT : StayStatus.CANCELLED, b.getStatus());
        }
        assertEquals("FIRST1", b.getFirstPaymentReference());
        assertNull(b.getDownpaymentRefund());
        assertNull(b.getFlaggedAt());
        assertEquals(0, stays.countHostCancelled(owner.getId(), ManilaTime.now().minusDays(30)));
        List<String> notes = em.createQuery("SELECT r.note FROM Report r WHERE r.targetUser.id = :id", String.class).setParameter("id", owner.getId()).getResultList();
        assertEquals(1, notes.size());
        assertTrue(notes.get(0).contains("SECOND2, first sent as FIRST1"));
    }

    @Test
    void aBookingKeepsTheTimeAndPinItWasMadeWith() {
        StayBooking b = stay(3, 5);
        inn.setCheckInTime(java.time.LocalTime.of(13, 0));
        inn.setLat(15.1);
        inn.setLng(120.6);
        b.rememberPlace();
        inn.setCheckInTime(java.time.LocalTime.of(20, 0));
        inn.setLat(10.0);
        assertEquals(b.getCheckIn().atTime(13, 0), StayLifecycleService.checkInOpens(b));
        assertEquals(15.1, b.pin().getLat());
    }

    // Rule 14

    @Test
    void turningOffAStoreEndsWhatItHasNotAnswered() {
        MerchantOrder asked = order(MerchantOrderStatus.PENDING_MERCHANT), cooking = order(MerchantOrderStatus.PREPARING);
        as(admin());
        var off = new com.wegotcha.backend.dto.UpdateCatalogPartnerModerationRequest();
        off.setIsVerified(true);
        off.setIsActive(false);
        admin.moderateMerchant(store.getId(), off);
        em.flush();
        assertEquals(MerchantOrderStatus.CANCELLED, asked.getStatus());
        assertEquals(MerchantOrderStatus.PREPARING, cooking.getStatus());
    }

    @Test
    void turningOffAServiceEndsItsOpenBookings() {
        JobPost booking = gig(client, JobStatus.OPEN);
        booking.setSourceType(GigSourceType.SERVICE);
        booking.setTargetProviderId(77_001L);
        em.flush();
        suspensions.stopService(77_001L);
        assertEquals(JobStatus.CANCELLED, booking.getStatus());
    }

    @Test
    void movingAnApprovedListingIsToldToTheAdmin() {
        ListingPlace was = new ListingPlace("Store", "B", "C", 15.2, 120.5);
        was.tellAdminsOfChange(new ListingPlace("Store", "B", "C", 15.2005, 120.5), events::add, 1L, "store", "merchants", 5L);
        assertFalse(events.told("listing-changed:merchants:5"));
        was.tellAdminsOfChange(new ListingPlace("Store", "B", "C", 15.21, 120.5), events::add, 1L, "store", "merchants", 5L);
        assertTrue(events.told("listing-changed:merchants:5"));
    }
}
