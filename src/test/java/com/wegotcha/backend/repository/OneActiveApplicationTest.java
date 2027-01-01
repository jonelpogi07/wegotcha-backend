package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The database itself refuses what two taps at the same moment could do. */
@SpringBootTest
@Transactional
@org.springframework.test.context.jdbc.Sql("classpath:db/migration/V81__one_active_application.sql")
class OneActiveApplicationTest {
    @Autowired UserRepository users;
    @Autowired JobPostRepository jobs;
    @Autowired ApplicationRepository applications;

    private User user() {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@one.test").password("x").firstName("A").lastName("B").role(Role.USER).build());
    }

    private JobPost gig() {
        return jobs.saveAndFlush(JobPost.builder().title("Wash the car").poster(user()).status(JobStatus.OPEN).build());
    }

    private Application apply(JobPost gig, User who, ApplicationStatus status) {
        return applications.saveAndFlush(Application.builder().job(gig).applicant(who).status(status).build());
    }

    @Test
    void aPersonHasOneActiveApplicationPerGigButMayApplyAgainAfterward() {
        JobPost gig = gig();
        User ana = user();
        apply(gig, ana, ApplicationStatus.CANCELLED);
        apply(gig, ana, ApplicationStatus.REJECTED);
        apply(gig, ana, ApplicationStatus.PENDING);
        apply(gig(), ana, ApplicationStatus.PENDING);
        assertThrows(DataIntegrityViolationException.class, () -> apply(gig, ana, ApplicationStatus.INVITED));
    }

    @Test
    void aGigHasOneHiredPerson() {
        JobPost gig = gig();
        apply(gig, user(), ApplicationStatus.ACCEPTED);
        apply(gig, user(), ApplicationStatus.PENDING);
        assertThrows(DataIntegrityViolationException.class, () -> apply(gig, user(), ApplicationStatus.ACCEPTED));
    }
}
