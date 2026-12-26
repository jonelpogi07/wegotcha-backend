package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.NotificationRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The real queries, locks and notifications behind "Still need help?". */
@SpringBootTest
@Transactional
class QuietGigFlowTest {
    @Autowired ExpiredGigService service;
    @Autowired JobPostRepository jobs;
    @Autowired UserRepository users;
    @Autowired NotificationRepository notifications;

    @Test
    void asksThenClosesAndTellsThePoster() {
        User poster = users.save(User.builder().email("quiet-" + UUID.randomUUID() + "@test.invalid").password("test")
            .firstName("Quiet").lastName("Gig").role(Role.USER).build());
        LocalDateTime noon = ManilaTime.now().toLocalDate().atTime(12, 0);
        Long id = jobs.save(JobPost.builder().title("Quiet").description("Quiet").poster(poster).category(JobCategory.CLEANING)
            .compensationType(CompensationType.FIXED).amount(100.0).barangay("Anupul").city("Bamban")
            .timing(JobTiming.URGENT).createdAt(noon.minusDays(3)).build()).getId();

        service.checkQuietGigs(noon);
        assertNotNull(jobs.findById(id).orElseThrow().getStillOpenAskedAt());
        assertTrue(notifications.existsByUserIdAndEventKey(poster.getId(),
            "still-needed:" + id + ":" + noon), "poster is asked");

        service.checkQuietGigs(noon.plusDays(1));
        assertEquals(JobStatus.CANCELLED, jobs.findById(id).orElseThrow().getStatus());
        assertTrue(notifications.existsByUserIdAndEventKey(poster.getId(), "gig-unanswered-poster:" + id));
    }
}
