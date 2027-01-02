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

/** The rules of docs/superpowers/specs/2027-01-03-business-gap-fixes-design.md on a real database. */
@SpringBootTest
@Transactional
class BusinessGapsTest {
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

    @Test
    void anUnusedCodeIsAskedTwiceThenClosesWithoutAFee() {
        happened.sweep(noon.withHour(23));
        assertEquals(0, gig.getHappenedAsks()); // not at night
        happened.sweep(noon);
        happened.sweep(noon.plusHours(1));
        em.flush();
        assertEquals(1, gig.getHappenedAsks());
        happened.sweep(noon.plusDays(1));
        em.flush();
        assertEquals(2, gig.getHappenedAsks());
        happened.sweep(noon.plusDays(2));
        assertEquals(JobStatus.CANCELLED, gig.getStatus());
        assertEquals(1000, coins(worker));
        assertEquals(1, jobRepo.countCodeUnused(worker.getId(), noon.minusDays(30)));
    }

    @Test
    void anOpenReportAndAnyDayWorkAreNotAskedYet() {
        Report open = save(Report.builder().reporter(client).targetUser(worker).job(gig).status(ReportStatus.PENDING).reportedAt(ManilaTime.now()).build());
        em.flush();
        happened.sweep(noon);
        assertEquals(0, gig.getHappenedAsks()); // an admin decides first
        open.setStatus(ReportStatus.REJECTED);
        gig.setScheduledAt(null);
        gig.setTiming(JobTiming.FLEXIBLE);
        hired.setStatusChangedAt(noon.minusDays(11));
        em.flush();
        happened.sweep(noon);
        assertEquals(0, gig.getHappenedAsks());
        hired.setStatusChangedAt(noon.minusDays(12));
        em.flush();
        happened.sweep(noon);
        assertEquals(1, gig.getHappenedAsks());
    }

    @Test
    void aYesStandsAfterADayAndTheFeeIsTaken() {
        assertEquals(409, refused(() -> says(worker, true))); // not asked yet
        happened.sweep(noon);
        says(worker, true);
        assertEquals(1000, coins(worker));
        as(client);
        assertEquals(409, refused(() -> jobs.cancel(gig.getId(), null)));
        as(worker);
        assertEquals(409, refused(() -> applications.cancel(hired.getId(), null)));
        happened.sweep(noon.plusDays(1)); // no more questions, and it must not close
        autoComplete.closeDue();
        assertEquals(JobStatus.IN_PROGRESS, gig.getStatus());
        gig.setSaidHappenedAt(ManilaTime.now().minusHours(25));
        em.flush();
        autoComplete.closeDue();
        assertEquals(JobStatus.COMPLETED, gig.getStatus());
        assertEquals(950, coins(worker));
    }

    @Test
    void twoYesCompleteNowAndDifferentAnswersGoToTheAdmin() {
        happened.sweep(noon);
        says(client, false);
        says(worker, true);
        assertEquals(JobPost.HAPPENED_DISPUTE, gig.getFlagReason());
        assertNotNull(gig.getFlaggedAt());
        happened.settle(gig, false, null); // let them continue: everything starts again
        assertNull(gig.getFlaggedAt());
        happened.sweep(noon.plusDays(3));
        says(client, true);
        says(worker, true);
        assertEquals(JobStatus.COMPLETED, gig.getStatus());
    }

    @Test
    void theThirdNotFinishedWaitsForAnAdminAndDoneStopsTheCancel() {
        gig.setArrivedAt(ManilaTime.now());
        for (int i = 1; i <= 3; i++) {
            as(worker);
            jobs.complete(gig.getId(), null);
            as(client);
            assertEquals(409, refused(() -> jobs.cancel(gig.getId(), null)));
            jobs.notFinished(gig.getId());
            jobs.notFinished(gig.getId()); // a double tap is one answer
            assertEquals(i, gig.getNotFinishedCount());
        }
        assertEquals(JobPost.NOT_FINISHED, gig.getFlagReason());
        as(worker);
        assertEquals(409, refused(() -> jobs.complete(gig.getId(), null)));
        gig.setNotFinishedAt(ManilaTime.now().minusDays(9));
        gig.setArrivedAt(ManilaTime.now().minusDays(9));
        em.flush();
        autoComplete.closeDue();
        assertEquals(JobStatus.IN_PROGRESS, gig.getStatus());
    }

    @Test
    void theMissingPartOfAFeeIsOwedAndPaidByTheNextGigCoins() {
        em.createQuery("UPDATE User u SET u.gigCoins = 20 WHERE u.id = :id").setParameter("id", worker.getId()).executeUpdate();
        em.refresh(worker);
        ledger.chargeFee(worker, 50, TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING, "Gigster fee", gig, "/top-up");
        assertEquals(0, coins(worker));
        assertEquals(30, fees.owed(worker.getId()));
        assertEquals(409, refused(() -> fees.requireNothingOwed(worker.getId())));
        JobPost other = gig(client, JobStatus.OPEN);
        other.setScheduledAt(ManilaTime.now().plusDays(2));
        other.setIsScreened(true);
        Application a = save(Application.builder().job(other).applicant(worker).status(ApplicationStatus.OFFERED).build());
        as(worker);
        assertEquals(409, refused(() -> applications.respondInvitation(a.getId(), java.util.Map.of("response", "accept"))));
        assertEquals(0, ledger.creditUser(worker, 10, TransactionType.ADMIN_ADJUSTMENT, "top-up", null, "admin"));
        assertEquals(20, fees.owed(worker.getId()));
        assertEquals(80, ledger.creditUser(worker, 100, TransactionType.ADMIN_ADJUSTMENT, "top-up", null, "admin"));
        assertEquals(0, fees.owed(worker.getId()));
        assertEquals(80, coins(worker));
    }

    @Test
    void aGigCanBeAppliedToTwiceAndNeverByItsPoster() {
        JobPost open = gig(client, JobStatus.OPEN);
        open.setScheduledAt(ManilaTime.now().plusDays(2));
        as(client);
        assertEquals(403, refused(() -> jobs.apply(open.getId(), null)));
        for (int i = 0; i < 2; i++) {
            as(worker);
            Long id = jobs.apply(open.getId(), null).getId();
            em.flush();
            applications.cancel(id, null);
            em.flush();
        }
        assertEquals(409, refused(() -> jobs.apply(open.getId(), null)));
    }

    @Test
    void suspendingCancelsWhatDidNotStartAndMarksTheRest() {
        JobPost posted = gig(worker, JobStatus.OPEN), applied = gig(client, JobStatus.OPEN);
        Application a = save(Application.builder().job(applied).applicant(worker).status(ApplicationStatus.PENDING).build());
        gig.setArrivedAt(ManilaTime.now());
        MerchantOrder asked = order(MerchantOrderStatus.PENDING_MERCHANT), cooking = order(MerchantOrderStatus.PREPARING);
        StayBooking coming = stay(3, 5), there = stay(-1, 2);
        em.flush();
        assertEquals(7, suspensions.openWork(worker.getId()).size());
        assertEquals(3, suspensions.openWork(worker.getId()).stream().filter(w -> w.started()).count());

        suspensions.stopWork(worker);
        em.flush();
        assertEquals(JobStatus.CANCELLED, posted.getStatus());
        assertEquals(JobStatus.OPEN, applied.getStatus());
        assertEquals(ApplicationStatus.CANCELLED, a.getStatus());
        assertEquals(JobStatus.IN_PROGRESS, gig.getStatus());
        assertEquals(JobPost.SUSPENDED, gig.getFlagReason());
        assertEquals(MerchantOrderStatus.CANCELLED, asked.getStatus());
        assertEquals(MerchantOrderStatus.PREPARING, cooking.getStatus());
        assertEquals("SUSPENDED", cooking.getFlagReason());
        assertEquals(StayStatus.CANCELLED, coming.getStatus());
        assertEquals(StayStatus.CONFIRMED, there.getStatus());
        assertEquals(StayBooking.SUSPENDED, there.getFlagReason());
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

    @Test
    void aHostIsAskedAfterCheckOutAndTheirNoCanBeChecked() {
        StayBooking b = stay(-3, -1);
        em.flush();
        assertTrue(stays.findToAskHostIds(ManilaTime.today(), ManilaTime.now().minusDays(1)).contains(b.getId()));
        assertEquals(409, refused(() -> stayLife.cancel(owner, b.getId(), "reason")));
        stayLife.answerStayed(owner, b.getId(), false);
        em.flush();
        assertEquals(StayStatus.NO_SHOW, b.getStatus());
        assertEquals(1, stays.countSaidNoGuest(owner.getId(), ManilaTime.now().minusDays(30)));
        assertEquals(1000, coins(owner));
        stayLife.disputeNoShow(worker, b.getId());
        assertEquals(StayBooking.GUEST_SAYS_STAYED, b.getFlagReason());
        stayLife.settle(b.getId(), StayLifecycleService.Settle.STAYED);
        assertEquals(StayStatus.COMPLETED, b.getStatus());
        assertNull(b.getFlaggedAt());
    }

    @Test
    void threeDropsInAWeekRestTheRiderForADay() {
        MerchantOrder[] o = {order(MerchantOrderStatus.SEARCHING_RIDER), order(MerchantOrderStatus.SEARCHING_RIDER), order(MerchantOrderStatus.SEARCHING_RIDER), order(MerchantOrderStatus.SEARCHING_RIDER)};
        drops.record(owner.getId(), o[0]);
        drops.record(owner.getId(), o[1]);
        store.setIsOpen(false);
        drops.record(owner.getId(), o[2]); // the store closed: not the rider's fault
        em.flush();
        assertNull(drops.restsUntil(owner.getId()));
        assertEquals(403, refused(() -> drops.requireMayTake(owner.getId(), o[0].getId())));
        drops.requireMayTake(owner.getId(), o[3].getId());
        store.setIsOpen(true);
        drops.record(owner.getId(), o[3]);
        em.flush();
        assertNotNull(drops.restsUntil(owner.getId()));
        assertEquals(403, refused(() -> drops.requireNotResting(owner.getId())));
    }

    @Test
    void aStoreWithOpenOrdersStaysAndOneWithHistoryIsOnlyClosed() {
        MerchantOrder o = order(MerchantOrderStatus.PENDING_MERCHANT);
        as(owner);
        assertEquals(409, refused(() -> merchants.delete(store.getId())));
        o.setStatus(MerchantOrderStatus.DELIVERED);
        em.flush();
        merchants.delete(store.getId());
        em.flush();
        assertNotNull(em.find(Merchant.class, store.getId()).getClosedAt());
    }

    @Test
    void anAdminWhoSuspendsSomeoneStopsTheirWork() {
        User boss = user("Boss");
        boss.setRole(Role.ADMIN);
        as(boss);
        var req = new com.wegotcha.backend.dto.UpdateUserStatusRequest(false);
        admin.setUserStatus(worker.getId(), req);
        em.flush();
        assertEquals(JobStatus.CANCELLED, gig.getStatus());
        assertEquals(List.of(), suspensions.openWork(worker.getId()));
    }
}
