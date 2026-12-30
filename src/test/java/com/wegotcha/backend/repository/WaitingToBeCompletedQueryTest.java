package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.support.LocalDbTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Only hired work whose worker arrived in the window and that is still in progress. */
class WaitingToBeCompletedQueryTest extends LocalDbTest {
    @Autowired UserRepository users;
    @Autowired JobPostRepository jobs;

    private final LocalDateTime noon = LocalDateTime.of(2027, 1, 10, 12, 0);

    private Long gig(User client, JobStatus status, LocalDateTime arrivedAt) {
        return jobs.saveAndFlush(JobPost.builder().title("Clean").description("Clean").category(JobCategory.CLEANING).poster(client)
            .barangay("Anupul").city("Bamban").amount(100.0).status(status).acceptedApplicationId(1L).arrivedAt(arrivedAt).build()).getId();
    }

    @Test
    void findsOnlyArrivedWorkStillInProgress() {
        User client = users.saveAndFlush(User.builder().email("wait@example.test").password("x").firstName("Ana").lastName("Cruz").gigCoins(0).build());
        Long waiting = gig(client, JobStatus.IN_PROGRESS, noon);
        gig(client, JobStatus.IN_PROGRESS, null);
        gig(client, JobStatus.IN_PROGRESS, noon.minusDays(3));
        gig(client, JobStatus.COMPLETED, noon);
        assertEquals(List.of(waiting), jobs.findWaitingToBeCompleted(noon.minusDays(1), noon.plusHours(1)).stream().map(JobPost::getId).toList());
    }
}
