package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.*;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.NoShowReportRequest;
import com.wegotcha.backend.repository.ChatMessageRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validator;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** What someone picks and writes in a no-show report reaches the admin, and the note reaches nobody else. */
@SpringBootTest
@Transactional
class NoShowReportTest {
    @Autowired EntityManager em;
    @Autowired JobController jobs;
    @Autowired ApplicationController applications;
    @Autowired ChatMessageRepository messages;
    @Autowired Validator validator;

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
        job = save(JobPost.builder().poster(client).title("Clean").description("d").category(JobCategory.CLEANING).amount(500.0)
            .compensationType(CompensationType.FIXED).status(JobStatus.IN_PROGRESS).barangay("B").city("C").build());
        application = save(Application.builder().job(job).applicant(gigster).status(ApplicationStatus.ACCEPTED).build());
        job.setAcceptedApplicationId(application.getId());
        em.flush();
    }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private Report report(Long id) { return em.find(Report.class, id); }

    @Test
    void theClientsChoiceAndNoteAreSavedAndTheNoteStaysOutOfTheChat() {
        as(client);
        jobs.reportNoShow(job.getId(), new NoShowReportRequest("CANCELLED", "  Texted me at 8 that they are sick  "));
        Long id = job.getReportId();

        assertEquals("Cancelled, reported by client", report(id).getReason());
        assertEquals("Texted me at 8 that they are sick", report(id).getNote());
        var notice = messages.findTop10ByThreadIdOrderByCreatedAtDescIdDesc(-id).get(0);
        assertTrue(notice.getBody().contains("Cancelled, reported by client"));
        assertFalse((notice.getBody() + notice.getData()).contains("sick"));
    }

    @Test
    void theGigstersChoiceAndNoteAreSaved() {
        as(gigster);
        applications.reportNoShow(application.getId(), new NoShowReportRequest("NO_SHOW", "Nobody was home"));

        assertEquals("No-show reported by gigster", report(application.getReportId()).getReason());
        assertEquals("Nobody was home", report(application.getReportId()).getNote());
    }

    @Test
    void anOlderAppThatSendsNothingStillWorks() {
        as(client);
        jobs.reportNoShow(job.getId(), null);
        Long id = job.getReportId();
        assertEquals("No-show reported by client", report(id).getReason());
        assertNull(report(id).getNote());
    }

    @Test
    void cancellingAfterArrivingKeepsItsOwnReason() {
        job.setStatus(JobStatus.CANCELLED);
        job.setArrivedAt(ManilaTime.now());
        as(client);
        jobs.reportNoShow(job.getId(), new NoShowReportRequest("NO_SHOW", " "));
        Long id = job.getReportId();
        assertEquals("Cancelled after arriving, reported by client", report(id).getReason());
        assertNull(report(id).getNote());
    }

    @Test
    void otherChoicesAndLongNotesAreRefused() {
        assertFalse(validator.validate(new NoShowReportRequest("Hindi sumipot", null)).isEmpty());
        assertFalse(validator.validate(new NoShowReportRequest("NO_SHOW", "x".repeat(501))).isEmpty());
        assertTrue(validator.validate(new NoShowReportRequest("NO_SHOW", "x".repeat(500))).isEmpty());
    }
}
