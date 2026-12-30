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

    @Test
    void theHiredWorkerClosesTheGigAfterArrivingAndPaysTheSavedFee() {
        as(gigster);
        assertThrows(ResponseStatusException.class, () -> jobs.complete(job.getId())); // no arrival code yet
        job.setArrivedAt(ManilaTime.now());
        jobs.complete(job.getId());
        assertEquals(JobStatus.COMPLETED, job.getStatus());
        em.flush();
        em.refresh(gigster);
        assertEquals(950, gigster.getGigCoins());
        as(user("Stranger"));
        assertEquals(403, refused(() -> jobs.complete(job.getId())));
    }

    @Test
    void notFinishedStartsTheThreeDaysAgain() {
        LocalDateTime cutoff = ManilaTime.now().minusDays(3);
        assertFalse(repo.findDueForAutoCompleteIds(cutoff).contains(job.getId()));
        job.setArrivedAt(cutoff.minusHours(1));
        em.flush();
        assertTrue(repo.findDueForAutoCompleteIds(cutoff).contains(job.getId()));
        as(gigster);
        assertEquals(403, refused(() -> jobs.notFinished(job.getId())));
        as(client);
        jobs.notFinished(job.getId());
        em.flush();
        assertFalse(repo.findDueForAutoCompleteIds(cutoff).contains(job.getId()));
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
