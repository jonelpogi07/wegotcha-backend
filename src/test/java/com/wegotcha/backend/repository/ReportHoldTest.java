package com.wegotcha.backend.repository;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Which reports keep chat photos, on a real database. */
@SpringBootTest
@Transactional
class ReportHoldTest {
    private static final List<Long> NOTHING = List.of(-987654321L);

    @Autowired ReportRepository reports;
    @Autowired AppealRepository appeals;
    @Autowired UserRepository users;
    @Autowired JobPostRepository jobs;
    @MockBean com.wegotcha.backend.service.CloudinaryService cloudinary;
    @MockBean com.wegotcha.backend.service.PushService push;

    private User user() {
        return users.save(User.builder().email(UUID.randomUUID() + "@hold.test").password("x").firstName("A").lastName("B").build());
    }

    private Report report(Report.ReportBuilder r) {
        return reports.saveAndFlush(r.reason("OTHER").build());
    }

    private boolean holds(List<Long> threads, Long job, Long order, Long property, Long guest) {
        return reports.holdsChatPhotos(threads, job, order, property, guest, ManilaTime.now());
    }

    private boolean holdsThread(long thread) { return holds(List.of(thread), null, null, null, null); }

    @Test
    void openReportsHoldAndDecidedOnesRelease() {
        Report r = report(Report.builder().type(ReportType.CHAT_REPORT).chatThreadId(-555L));
        assertTrue(holdsThread(-555L));
        for (ReportStatus decided : List.of(ReportStatus.RESOLVED, ReportStatus.REJECTED, ReportStatus.REFUNDED)) {
            r.setStatus(decided);
            reports.saveAndFlush(r);
            assertFalse(holdsThread(-555L), decided.name());
        }
        r.setAppealDeadline(ManilaTime.now().plusHours(1));
        reports.saveAndFlush(r);
        assertTrue(holdsThread(-555L), "the appeal time has not passed");
        r.setAppealDeadline(ManilaTime.now().minusHours(1));
        r.setStatus(ReportStatus.APPEALED);
        reports.saveAndFlush(r);
        assertFalse(holdsThread(-555L));
        appeals.saveAndFlush(Appeal.builder().report(r).appellant(user()).reason("no").status(AppealStatus.PENDING).build());
        assertTrue(holdsThread(-555L), "appeal waiting for the admin");
    }

    @Test
    void matchesTheGigTheOrderAndTheGuestsReportAboutTheStay() {
        User guest = user();
        JobPost job = jobs.saveAndFlush(JobPost.builder().title("Wash").poster(guest).status(JobStatus.COMPLETED).build());
        long base = System.nanoTime(); // ids no other test uses
        report(Report.builder().type(ReportType.GIG_REPORT).job(job));
        report(Report.builder().type(ReportType.LISTING_REPORT).targetKind("GIG").targetId(base));
        report(Report.builder().type(ReportType.USER_REPORT).targetKind("MERCHANT_ORDER").targetId(base + 1));
        report(Report.builder().type(ReportType.LISTING_REPORT).targetKind("PROPERTY").targetId(base + 2).reporter(guest));

        assertTrue(holds(NOTHING, job.getId(), null, null, null));
        assertTrue(holds(NOTHING, base, null, null, null));
        assertTrue(holds(NOTHING, null, base + 1, null, null));
        assertTrue(holds(NOTHING, null, null, base + 2, guest.getId()));
        assertFalse(holds(NOTHING, null, null, base + 2, guest.getId() + 1), "somebody else's report about the property");
        assertFalse(holds(NOTHING, null, base, null, null));
        assertFalse(holds(NOTHING, null, null, null, null));
    }
}
