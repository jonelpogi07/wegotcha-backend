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
