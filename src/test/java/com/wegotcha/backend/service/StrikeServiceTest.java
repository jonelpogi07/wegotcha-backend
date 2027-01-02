package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StrikeServiceTest {
    private final ReportRepository reports = mock(ReportRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final StrikeService service = new StrikeService(reports, users, jobs, notifications, org.mockito.Mockito.mock(JobCompletionService.class));
    private final User target = User.builder().id(5L).firstName("Ron").lastName("Cruz").build();
    private final User admin = User.builder().id(1L).role(Role.ADMIN).build();
    private final JobPost job = JobPost.builder().id(9L).status(JobStatus.IN_PROGRESS).build();
    private final Report report = Report.builder().id(7L).type(ReportType.GIG_REPORT).status(ReportStatus.PENDING).targetUser(target).job(job).build();

    @BeforeEach
    void setUp() {
        when(users.findByIdForUpdate(5L)).thenReturn(Optional.of(target));
        when(users.findByRole(Role.ADMIN)).thenReturn(List.of(admin));
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
    }

    private void confirmedBefore(long count) {
        when(reports.countByTargetUserIdAndTypeAndStatusAndReportedAtAfterAndIdNot(eq(5L), eq(ReportType.GIG_REPORT), eq(ReportStatus.RESOLVED), any(), eq(7L)))
            .thenReturn(count);
        service.confirm(report);
    }

    @Test
    void theFirstIsAWarningAndClosesTheGigNobodyWentTo() {
        confirmedBefore(0);
        assertEquals(ReportStatus.RESOLVED, report.getStatus());
        assertEquals(JobStatus.CANCELLED, job.getStatus());
        assertNull(target.getPausedUntil());
        verify(notifications).notify(eq(target), isNull(), eq(NotificationType.ACCOUNT), startsWith("Warning"), anyString(), isNull(), eq("strike:7"));
    }

    @Test
    void theSecondPausesForSevenDays() {
        confirmedBefore(1);
        assertTrue(target.getPausedUntil().isAfter(ManilaTime.now().plusDays(6)));
        verify(notifications, never()).notify(eq(admin), any(), any(), anyString(), anyString(), any(), anyString());
    }

    @Test
    void theThirdAsksTheAdmin() {
        confirmedBefore(2);
        verify(notifications).notify(eq(admin), isNull(), eq(NotificationType.REPORT), eq("Decide on a ban"), anyString(), eq("/admin?tab=users"), eq("strike:7:1"));
        assertNotEquals(Boolean.FALSE, target.getEnabled()); // only an admin bans
    }

    @Test
    void workThatStartedIsNotCancelled() {
        job.setArrivedAt(ManilaTime.now());
        confirmedBefore(0);
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());
    }
}
