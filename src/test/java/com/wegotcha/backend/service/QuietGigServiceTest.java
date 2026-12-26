package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class QuietGigServiceTest {
    private static final LocalDateTime DAY = LocalDateTime.of(2026, 12, 28, 0, 0);
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository apps = mock(ApplicationRepository.class);
    private final ChatNotificationService chat = mock(ChatNotificationService.class);
    private final ExpiredGigService service =
        new ExpiredGigService(jobs, apps, mock(GigCoinLedgerService.class), mock(SystemSettingsService.class), chat);

    private JobPost gig(JobTiming timing, LocalDateTime created) {
        JobPost j = JobPost.builder().id(5L).title("Linis").poster(User.builder().id(1L).build()).timing(timing).createdAt(created).build();
        when(jobs.findQuietOpenGigIds(any())).thenReturn(List.of(5L));
        when(jobs.findByIdForUpdate(5L)).thenReturn(Optional.of(j));
        when(apps.countByJobIdAndStatusNotIn(eq(5L), any())).thenReturn(1L);
        return j;
    }

    private static LocalDateTime at(int day, int hour) { return DAY.plusDays(day).plusHours(hour); }

    @Test
    void todayGigIsAskedInTheEveningThenClosedADayLater() {
        JobPost j = gig(JobTiming.URGENT, at(0, 9));
        service.checkQuietGigs(at(0, 17));
        verify(chat, never()).postStillNeeded(any());

        service.checkQuietGigs(at(0, 18));
        service.checkQuietGigs(at(0, 19));
        verify(chat, times(1)).postStillNeeded(j);
        assertEquals(at(0, 18), j.getStillOpenAskedAt());

        service.checkQuietGigs(at(1, 17));
        assertEquals(JobStatus.OPEN, j.getStatus());
        service.checkQuietGigs(at(1, 18));
        assertEquals(JobStatus.CANCELLED, j.getStatus());
        verify(chat).postGigUnansweredClosed(eq(j), any());
        verify(chat, never()).postGigExpiredNoticeToPoster(any());
    }

    @Test
    void lateTodayGigWaitsForTheMorning() {
        JobPost j = gig(JobTiming.URGENT, at(0, 17));
        service.checkQuietGigs(at(0, 18));
        service.checkQuietGigs(at(0, 23));
        service.checkQuietGigs(at(1, 5));
        assertNull(j.getStillOpenAskedAt());
        service.checkQuietGigs(at(1, 7));
        assertNotNull(j.getStillOpenAskedAt());
    }

    @Test
    void aYesStartsTheClockAgain() {
        JobPost j = gig(JobTiming.URGENT, at(0, 9));
        service.checkQuietGigs(at(0, 18));
        j.keepOpen();
        j.setStillOpenAt(at(0, 20));
        assertNull(j.getStillOpenAskedAt());
        service.checkQuietGigs(at(1, 17));
        assertEquals(JobStatus.OPEN, j.getStatus());
    }

    @Test
    void aYesInTheEveningIsNotAskedAgainNextMorning() {
        JobPost j = gig(JobTiming.URGENT, at(0, 9));
        j.setStillOpenAt(at(0, 20));
        service.checkQuietGigs(at(1, 8));
        assertNull(j.getStillOpenAskedAt());
        service.checkQuietGigs(at(1, 18));
        assertNotNull(j.getStillOpenAskedAt());
    }

    @Test
    void flexibleGigIsAskedAfterTwoWeeksAndDatedGigNever() {
        JobPost flexible = gig(JobTiming.FLEXIBLE, at(0, 9));
        service.checkQuietGigs(at(13, 12));
        assertNull(flexible.getStillOpenAskedAt());
        service.checkQuietGigs(at(14, 12));
        assertNotNull(flexible.getStillOpenAskedAt());

        JobPost dated = gig(JobTiming.SCHEDULED, at(0, 9));
        dated.setScheduledAt(at(60, 9));
        service.checkQuietGigs(at(30, 19));
        assertNull(dated.getStillOpenAskedAt());
    }

    @Test
    void noApplicantsAlertGoesOutOnceAndOnlyWhenNobodyApplied() {
        JobPost j = gig(JobTiming.URGENT, at(0, 9));
        service.checkQuietGigs(at(0, 12));
        verify(chat, never()).postNoApplicants(any());

        when(apps.countByJobIdAndStatusNotIn(eq(5L), any())).thenReturn(0L);
        service.checkQuietGigs(at(0, 10));
        verify(chat, never()).postNoApplicants(any());
        service.checkQuietGigs(at(0, 11));
        service.checkQuietGigs(at(0, 12));
        verify(chat, times(1)).postNoApplicants(j);
    }

    @Test
    void flexibleGigWaitsADayForTheNoApplicantsAlert() {
        JobPost j = gig(JobTiming.FLEXIBLE, at(0, 9));
        when(apps.countByJobIdAndStatusNotIn(eq(5L), any())).thenReturn(0L);
        service.checkQuietGigs(at(0, 20));
        verify(chat, never()).postNoApplicants(any());
        service.checkQuietGigs(at(1, 9));
        verify(chat).postNoApplicants(j);
    }

    @Test
    void oneMorningAlertCoversBothAndTheChoicesStayOnTheGigPage() {
        JobPost j = gig(JobTiming.URGENT, at(0, 22));
        when(apps.countByJobIdAndStatusNotIn(eq(5L), any())).thenReturn(0L);
        service.checkQuietGigs(at(1, 7));
        service.checkQuietGigs(at(1, 8));
        verify(chat, times(1)).postStillNeeded(j);
        verify(chat, never()).postNoApplicants(any());
        assertNotNull(j.getNoApplicantsAt());
    }

    @Test
    void aGigClosedMeanwhileIsLeftAlone() {
        JobPost j = gig(JobTiming.URGENT, at(0, 9));
        j.setStatus(JobStatus.CANCELLED);
        service.checkQuietGigs(at(0, 18));
        verifyNoInteractions(chat);
    }
}
