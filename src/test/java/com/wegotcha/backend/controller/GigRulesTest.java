package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.JobPostRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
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

/** Who may close a gig, when a no-show can be reported and when the price is locked, on a real database. */
@SpringBootTest
@Transactional
class GigRulesTest {
    @Autowired EntityManager em;
    @Autowired JobController jobs;
    @Autowired JobPostRepository repo;
    @Autowired ApplicationController applications;
    @Autowired com.wegotcha.backend.service.GigAutoCompleteService autoComplete;
    @Autowired com.wegotcha.backend.service.ExpiredGigService expired;
    @Autowired com.wegotcha.backend.service.EarningsService earnings;
    @Autowired com.wegotcha.backend.service.OpenFees fees;

    private User client, gigster;
    private JobPost job;
    private Application application;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName("T").role(Role.USER)
            .phone("09" + UUID.randomUUID().toString().substring(0, 9)).gigCoins(1000).build());
    }

    private void as(User u) { SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(u.getEmail(), "x", "ROLE_USER")); }

    @BeforeEach
    void gigInProgress() {
        client = user("Client");
        gigster = user("Gigster");
        job = save(JobPost.builder().poster(client).title("Clean").description("Clean the house please").category(JobCategory.CLEANING).amount(500.0)
            .timing(JobTiming.FLEXIBLE).compensationType(CompensationType.FIXED).status(JobStatus.IN_PROGRESS).barangay("B").city("C").gigsterFee(50).build());
        application = save(Application.builder().job(job).applicant(gigster).status(ApplicationStatus.ACCEPTED).build());
        job.setAcceptedApplicationId(application.getId());
        em.flush();
    }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private int refused(org.junit.jupiter.api.function.Executable e) {
        return assertThrows(ResponseStatusException.class, e).getStatusCode().value();
    }

    private List<Notification> sentTo(User u) {
        em.flush();
        return em.createQuery("SELECT n FROM Notification n WHERE n.user.id = :id", Notification.class).setParameter("id", u.getId()).getResultList();
    }

    @Test
    void aNoShowCannotBeReportedBeforeTheStartTime() {
        as(client);
        job.setScheduledAt(ManilaTime.now().plusHours(1));
        assertEquals(409, refused(() -> jobs.reportNoShow(job.getId(), null)));
        job.setScheduledAt(ManilaTime.now().minusMinutes(1));
        jobs.reportNoShow(job.getId(), null);
        assertNotNull(job.getReportId());
    }

    private long coins(User u) {
        em.flush();
        em.refresh(u);
        return u.getGigCoins();
    }

    @Test
    void theClientHas24HoursToObjectAfterTheWorkerSaysItIsDone() {
        as(gigster);
        assertEquals(409, refused(() -> jobs.complete(job.getId(), null))); // no arrival code yet
        job.setArrivedAt(ManilaTime.now());
        assertNotNull(jobs.complete(job.getId(), null).getWorkerDoneAt());
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());
        assertEquals(1000, coins(gigster)); // nothing is charged before it is really completed
        assertTrue(sentTo(client).stream().anyMatch(n -> n.getTitle().equals("Work is done?")));

        as(client);
        jobs.notFinished(job.getId());
        assertNull(job.getWorkerDoneAt());
        em.flush();
        autoComplete.closeDue();
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());

        as(gigster);
        jobs.complete(job.getId(), null);
        em.flush();
        autoComplete.closeDue();
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus()); // the 24 hours are not over
        job.setWorkerDoneAt(ManilaTime.now().minusHours(25));
        em.flush();
        autoComplete.closeDue();
        assertEquals(JobStatus.COMPLETED, job.getStatus());
        assertEquals(950, coins(gigster));
        as(user("Stranger"));
        assertEquals(403, refused(() -> jobs.complete(job.getId(), null)));
    }

    @Test
    void theClientCompletesAtOnce() {
        job.setArrivedAt(ManilaTime.now());
        as(client);
        jobs.complete(job.getId(), null);
        assertEquals(JobStatus.COMPLETED, job.getStatus());
        assertEquals(950, coins(gigster));
    }

    @Test
    void anHourlyGigPaysTheFeeForEveryHour() {
        job.setArrivedAt(ManilaTime.now());
        job.setCompensationType(CompensationType.HOURLY);
        job.setAmount(100.0);
        job.setGigsterFee(10);
        job.setGigsterFeePercent(10);
        as(gigster);
        assertEquals(400, refused(() -> jobs.complete(job.getId(), new CompleteGigRequest(null))));
        assertEquals(400, refused(() -> jobs.complete(job.getId(), new CompleteGigRequest(0.0))));
        assertEquals(400, refused(() -> jobs.complete(job.getId(), new CompleteGigRequest(Double.NaN))));
        jobs.complete(job.getId(), new CompleteGigRequest(3.0));
        assertTrue(sentTo(client).stream().anyMatch(n -> n.getBody().contains("Hours worked: 3.")));
        as(client);
        assertEquals(409, refused(() -> jobs.complete(job.getId(), new CompleteGigRequest(500.0)))); // the fee would empty the gigster's wallet
        assertEquals(1000, coins(gigster));
        jobs.complete(job.getId(), new CompleteGigRequest(2.5)); // the client may lower the hours
        assertEquals(2.5, job.getHoursWorked());
        assertEquals(975, coins(gigster));
        var entry = earnings.ledger(gigster.getId(), null, null, "GIG", 0, 10).getContent().get(0);
        assertEquals(250, entry.paid());
        assertFalse(entry.hourly()); // the total is known, so it is not shown as one hour
    }

    @Test
    void withoutTheGigstersHoursTheClientCanOnlyCountSinceTheArrival() {
        job.setArrivedAt(ManilaTime.now().minusMinutes(130));
        job.setCompensationType(CompensationType.HOURLY);
        job.setAmount(100.0);
        job.setGigsterFeePercent(10);
        as(client);
        assertEquals(409, refused(() -> jobs.complete(job.getId(), new CompleteGigRequest(3.5))));
        jobs.complete(job.getId(), new CompleteGigRequest(3.0)); // 2 hours and 10 minutes, rounded up
        assertEquals(970, coins(gigster));
    }

    @Test
    void notFinishedLetsTheGigsterWriteTheHoursAgain() {
        job.setArrivedAt(ManilaTime.now().minusHours(10));
        job.setCompensationType(CompensationType.HOURLY);
        as(gigster);
        jobs.complete(job.getId(), new CompleteGigRequest(3.0));
        as(client);
        jobs.notFinished(job.getId());
        assertNull(job.getHoursWorked());
        as(gigster);
        jobs.complete(job.getId(), new CompleteGigRequest(5.0));
        assertEquals(5.0, job.getHoursWorked());
    }

    @Test
    void anOldAppWithoutHoursStillCompletesAnHourlyGigAsOneHour() {
        job.setArrivedAt(ManilaTime.now());
        job.setCompensationType(CompensationType.HOURLY);
        as(client);
        jobs.complete(job.getId(), null);
        assertEquals(950, coins(gigster));
    }

    private static CancelStayRequest because(String reason) {
        CancelStayRequest r = new CancelStayRequest();
        r.setReason(reason);
        return r;
    }

    @Test
    void leavingAfterTheArrivalNeedsAReason() {
        job.setArrivedAt(ManilaTime.now());
        as(gigster);
        assertEquals(400, refused(() -> applications.cancel(application.getId(), because(" "))));
        assertEquals(400, refused(() -> applications.cancel(application.getId(), because("x".repeat(301)))));
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());
        applications.cancel(application.getId(), because("The house was empty"));
        assertEquals(JobStatus.CANCELLED, job.getStatus());
        assertTrue(sentTo(client).stream().anyMatch(n -> n.getBody().endsWith("Reason: The house was empty")));
    }

    @Test
    void onlyTheHiredPersonCanReportACancelledGig() {
        User other = user("Other");
        Application second = save(Application.builder().job(job).applicant(other).status(ApplicationStatus.PENDING).build());
        job.setStatus(JobStatus.CANCELLED);
        em.flush();
        as(other);
        assertEquals(403, refused(() -> applications.reportNoShow(second.getId(), null)));
        as(gigster);
        applications.reportNoShow(application.getId(), null);
        assertNotNull(application.getReportId());
    }

    @Test
    void theOnesNotChosenAreTold() {
        job.setStatus(JobStatus.OPEN);
        job.setAcceptedApplicationId(null);
        job.setIsScreened(true);
        gigster.setIdVerifiedAt(ManilaTime.now());
        application.setStatus(ApplicationStatus.OFFERED);
        User waiting = user("Waiting"), left = user("Left");
        save(Application.builder().job(job).applicant(waiting).status(ApplicationStatus.PENDING).build());
        save(Application.builder().job(job).applicant(left).status(ApplicationStatus.CANCELLED).build());
        em.flush();
        as(gigster);
        applications.respondInvitation(application.getId(), java.util.Map.of("response", "accept"));
        assertEquals(List.of("The client chose someone else for \"Clean\"."), sentTo(waiting).stream().map(Notification::getBody).toList());
        assertTrue(sentTo(left).isEmpty());
        assertEquals(10, job.getGigsterFeePercent());
    }

    /** Runs the timed job and reads everything again: it empties the session on the way. */
    private void close() {
        em.flush();
        expired.closePastDueGigs();
        em.flush();
        em.clear();
        job = em.find(JobPost.class, job.getId());
        application = em.find(Application.class, application.getId());
        client = em.find(User.class, client.getId());
        gigster = em.find(User.class, gigster.getId());
    }

    /** A direct booking of the gigster that was last touched this long ago. */
    private void booking(LocalDateTime at) {
        job.setStatus(JobStatus.OPEN);
        job.setAcceptedApplicationId(null);
        job.setTargetGigsterId(gigster.getId());
        job.setVisibility(GigVisibility.DIRECT);
        job.setCreatedAt(at);
        job.setUpdatedAt(at);
        application.setStatus(ApplicationStatus.INVITED);
        application.setCreatedAt(at);
        application.setStatusChangedAt(at);
        em.flush();
    }

    @Test
    void aBookingNobodyAnswersClosesAfter24Hours() {
        booking(ManilaTime.now().minusHours(23));
        close();
        assertEquals(JobStatus.OPEN, job.getStatus());

        booking(ManilaTime.now().minusHours(25));
        application.propose(OfferEntry.Party.APPLICANT, 600, null); // a new price is an answer
        close();
        assertEquals(JobStatus.OPEN, job.getStatus());

        application.setOfferHistory(List.of());
        close();
        assertEquals(JobStatus.CANCELLED, job.getStatus());
        String text = "\"Clean\" was closed because it was not answered for 24 hours.";
        assertTrue(sentTo(client).stream().anyMatch(n -> n.getBody().startsWith(text)));
        assertTrue(sentTo(gigster).stream().anyMatch(n -> n.getBody().startsWith(text)));
    }

    @Test
    void aHiredGigWhereNobodyArrivedClosesByItself() {
        LocalDateTime now = ManilaTime.now();
        job.setScheduledAt(now.minusDays(2));
        application.setStatusChangedAt(now.minusDays(20));
        close();
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());

        job.setScheduledAt(null); // any day: two weeks from the hiring
        application.setStatusChangedAt(now.minusDays(13));
        close();
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());

        job.setScheduledAt(now.minusDays(4));
        Report open = save(Report.builder().reporter(client).targetUser(gigster).job(job).status(ReportStatus.PENDING).reportedAt(now).build());
        close();
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus()); // an admin decides first

        em.find(Report.class, open.getId()).setStatus(ReportStatus.REJECTED);
        close();
        assertEquals(JobStatus.CANCELLED, job.getStatus());
        assertTrue(sentTo(client).stream().anyMatch(n -> n.getTitle().equals("Gig closed")));
        assertTrue(sentTo(gigster).stream().anyMatch(n -> n.getTitle().equals("Gig closed")));
    }

    @Test
    void oneWalletPaysForEverythingItsOwnerHasOpen() {
        assertEquals(50, fees.of(gigster.getId(), 0L));
        assertEquals(0, fees.of(gigster.getId(), job.getId()));
        Merchant store = save(Merchant.builder().owner(gigster).name("Store").barangay("B").city("C").build());
        save(MerchantOrder.builder().merchant(store).client(client).itemSubtotal(200.0).feeGigCoins(20).build());
        Property inn = save(Property.builder().owner(gigster).name("Inn").type(PropertyType.values()[0]).city("C").barangay("B").build());
        RoomType room = save(RoomType.builder().property(inn).name("Room").pricePerNight(1000.0).maxGuests(2).unitCount(1).build());
        save(StayBooking.builder().guest(client).property(inn).roomType(room).quantity(1).guests(1).checkIn(ManilaTime.today()).checkOut(ManilaTime.today().plusDays(1))
            .paymentMethod(PaymentMethod.CASH).totalPrice(1000.0).originalTotal(1000.0).status(StayStatus.CONFIRMED).build());
        ServiceProvider provider = save(ServiceProvider.builder().owner(gigster).name("Cleaners").category(ServiceCategory.CLEANING).barangay("B").city("C").build());
        save(JobPost.builder().poster(client).title("Deep").description("d").category(JobCategory.CLEANING).amount(300.0).platformFee(30.0).timing(JobTiming.FLEXIBLE)
            .compensationType(CompensationType.FIXED).status(JobStatus.OPEN).sourceType(GigSourceType.SERVICE).targetProviderId(provider.getId()).build());
        em.flush();
        assertEquals(50 + 20 + 100 + 30, fees.of(gigster.getId(), 0L));
        assertEquals(0, fees.of(client.getId(), 0L));
    }

    @Test
    void notFinishedStartsTheThreeDaysAgain() {
        LocalDateTime cutoff = ManilaTime.now().minusDays(3);
        assertFalse(repo.findDueForAutoCompleteIds(cutoff, ManilaTime.now().minusHours(24)).contains(job.getId()));
        job.setArrivedAt(cutoff.minusHours(1));
        em.flush();
        assertTrue(repo.findDueForAutoCompleteIds(cutoff, ManilaTime.now().minusHours(24)).contains(job.getId()));
        as(gigster);
        assertEquals(403, refused(() -> jobs.notFinished(job.getId())));
        as(client);
        jobs.notFinished(job.getId());
        em.flush();
        assertFalse(repo.findDueForAutoCompleteIds(cutoff, ManilaTime.now().minusHours(24)).contains(job.getId()));
        assertTrue(sentTo(gigster).stream().anyMatch(n -> n.getTitle().equals("Work not finished")));
        assertEquals(List.of(job.getId()), repo.findOpenGigsWithFee(gigster.getId(), 0L).stream().map(JobPost::getId).toList());
    }

    private UpdateJobPostRequest edit(double amount) {
        UpdateJobPostRequest r = new UpdateJobPostRequest();
        r.setTitle(job.getTitle());
        r.setDescription(job.getDescription());
        r.setCategory(job.getCategory());
        r.setCompensationType(job.getCompensationType());
        r.setTiming(job.getTiming());
        r.setAmount(amount);
        r.setBarangay("B");
        r.setCity("C");
        return r;
    }

    @Test
    void applicantsHearAboutANewPriceAndAnOfferLocksIt() {
        job.setStatus(JobStatus.OPEN);
        job.setAcceptedApplicationId(null);
        application.setStatus(ApplicationStatus.PENDING);
        em.flush();
        as(client);
        jobs.update(job.getId(), edit(500));
        assertTrue(sentTo(gigster).isEmpty()); // nothing they care about changed
        jobs.update(job.getId(), edit(650));
        assertEquals("\"Clean\" changed. New price: ₱650.", sentTo(gigster).get(0).getBody());

        application.setStatus(ApplicationStatus.OFFERED);
        em.flush();
        assertEquals(409, refused(() -> jobs.update(job.getId(), edit(400))));
        jobs.update(job.getId(), edit(650)); // the rest can still be edited
    }
}
