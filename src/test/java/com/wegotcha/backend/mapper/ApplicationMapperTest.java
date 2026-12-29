package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.ApplicationDTO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ApplicationMapperTest {

    private static ApplicationDTO mapWithStatus(ApplicationStatus status) {
        User poster = User.builder().id(21L).firstName("Jonel").lastName("Ramos").phone("09170000001").build();
        User gigster = User.builder().id(40L).firstName("Ana").lastName("Cruz").phone("09170000002").build();
        JobPost job = JobPost.builder().id(9L).title("Fix the tap").poster(poster).build();
        return ApplicationMapper.toDto(Application.builder().id(77L).job(job).applicant(gigster).status(status).build());
    }

    @Test
    void contactOnlyAfterAccept() {
        for (ApplicationStatus s : new ApplicationStatus[] { ApplicationStatus.SCREENING, ApplicationStatus.OFFERED }) {
            ApplicationDTO dto = mapWithStatus(s);
            assertNull(dto.getApplicantContact(), s + " applicant contact");
            assertNull(dto.getPosterContact(), s + " poster contact");
        }
        ApplicationDTO accepted = mapWithStatus(ApplicationStatus.ACCEPTED);
        assertEquals("09170000002", accepted.getApplicantContact().getPhoneNumber());
        assertEquals("09170000001", accepted.getPosterContact().getPhoneNumber());
    }

    @Test
    void theExactPlaceOpensOnlyAfterBothAccept() {
        JobPost job = JobPost.builder().id(9L).poster(User.builder().id(21L).build()).landmark("Green gate")
            .locationLat(15.27).locationLng(120.56).build();
        for (ApplicationStatus s : ApplicationStatus.values()) {
            var dto = ApplicationMapper.toDto(Application.builder().id(77L).job(job)
                .applicant(User.builder().id(40L).build()).status(s).build()).getJob();
            assertTrue(dto.getHasPlace(), s.name());
            assertEquals(s == ApplicationStatus.ACCEPTED, dto.getLocation() != null, s + " pin");
            assertEquals(s == ApplicationStatus.ACCEPTED, "Green gate".equals(dto.getLandmark()), s + " landmark");
        }
    }

    /** The Applied card shows what the gig looks like and when it is, before anyone accepts. */
    @Test
    void theGigsLookAndTimeAreAlwaysSent() {
        var when = java.time.LocalDateTime.of(2027, 1, 7, 9, 0);
        JobPost job = JobPost.builder().id(9L).poster(User.builder().id(21L).build()).images(java.util.List.of("a"))
            .cardColor(com.wegotcha.backend.domain.CardColor.PINK).cardDesign(com.wegotcha.backend.domain.CardDesign.HILLS)
            .timing(com.wegotcha.backend.domain.JobTiming.SCHEDULED).scheduledAt(when).build();
        var dto = ApplicationMapper.toDto(Application.builder().id(77L).job(job)
            .applicant(User.builder().id(40L).build()).status(ApplicationStatus.PENDING).build()).getJob();
        assertEquals(java.util.List.of("a"), dto.getImages());
        assertEquals(com.wegotcha.backend.domain.CardColor.PINK, dto.getCardColor());
        assertEquals(com.wegotcha.backend.domain.CardDesign.HILLS, dto.getCardDesign());
        assertEquals(when, dto.getScheduledAt());
    }

    @Test
    void gcashIsSharedOnlyWhileTheHiredPersonIsWorking() {
        User poster = User.builder().id(21L).build();
        User gigster = User.builder().id(40L).gcashAccountName("Ana C").gcashNumber("09170000002").gcashQrUrl("qr").build();
        JobPost job = JobPost.builder().id(9L).poster(poster).status(com.wegotcha.backend.domain.JobStatus.IN_PROGRESS).build();
        Application app = Application.builder().id(77L).job(job).applicant(gigster).status(ApplicationStatus.ACCEPTED).build();
        assertEquals("09170000002", ApplicationMapper.toDto(app).getApplicantContact().getGcashNumber());
        assertNull(ApplicationMapper.toDto(app).getPosterContact().getGcashNumber());
        job.setStatus(com.wegotcha.backend.domain.JobStatus.COMPLETED);
        assertNull(ApplicationMapper.toDto(app).getApplicantContact().getGcashNumber());
    }

    @Test
    void applicantCarriesRealRating() {
        User poster = User.builder().id(21L).build();
        User gigster = User.builder().id(40L).ratingAverage(4.25).ratingCount(4).build();
        JobPost job = JobPost.builder().id(9L).poster(poster).build();
        ApplicationDTO dto = ApplicationMapper.toDto(Application.builder().id(77L).job(job).applicant(gigster)
            .status(ApplicationStatus.SCREENING).build());
        assertEquals(4.25, dto.getApplicant().getRatingAverage());
        assertEquals(4, dto.getApplicant().getRatingCount());
    }

    /** The gigster's list hides the code entry and the no-show report from this. */
    @Test
    void mapsArrivalOnJob() {
        var at = java.time.LocalDateTime.of(2026, 12, 23, 10, 0);
        JobPost job = JobPost.builder().id(9L).poster(User.builder().id(21L).build()).arrivedAt(at).build();
        ApplicationDTO dto = ApplicationMapper.toDto(Application.builder().id(77L).job(job)
            .applicant(User.builder().id(40L).build()).status(ApplicationStatus.ACCEPTED).build());
        assertEquals(at, dto.getJob().getArrivedAt());
    }

    @Test
    void mapsTargetGigsterIdOnJob() {
        User poster = User.builder().id(21L).build();
        JobPost job = JobPost.builder().id(9L).poster(poster).targetGigsterId(40L).build();
        ApplicationDTO dto = ApplicationMapper.toDto(Application.builder().id(77L).job(job)
            .applicant(User.builder().id(40L).build()).status(ApplicationStatus.INVITED).build());
        assertEquals(40L, dto.getJob().getTargetGigsterId());
    }
}
