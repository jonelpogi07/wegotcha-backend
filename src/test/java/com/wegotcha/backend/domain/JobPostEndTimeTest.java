package com.wegotcha.backend.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class JobPostEndTimeTest {
    @Test
    void finishingAGigSavesTheTimeOnce() {
        JobPost j = JobPost.builder().status(JobStatus.IN_PROGRESS).build();
        j.setStatus(JobStatus.COMPLETED);
        LocalDateTime first = j.getCompletedAt();
        assertNotNull(first);
        j.setStatus(JobStatus.COMPLETED);
        assertEquals(first, j.getCompletedAt());
        assertNull(j.getCancelledAt());
    }

    @Test
    void cancellingSavesItsOwnTime() {
        JobPost j = JobPost.builder().status(JobStatus.OPEN).build();
        j.setStatus(JobStatus.CANCELLED);
        assertNotNull(j.getCancelledAt());
        assertNull(j.getCompletedAt());
    }

    @Test
    void anOlderFinishedGigStaysWithoutATime() {
        JobPost j = JobPost.builder().status(JobStatus.COMPLETED).build();
        j.setStatus(JobStatus.COMPLETED);
        j.setTitle("edited");
        assertNull(j.getCompletedAt());
    }
}
