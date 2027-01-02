package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GigAutoCompleteServiceTest {
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final JobCompletionService completion = mock(JobCompletionService.class);
    private final ChatNotificationService notices = mock(ChatNotificationService.class);
    private final GigAutoCompleteService service = new GigAutoCompleteService(jobs, applications, new GigHappenedService(jobs, applications, completion, notices, org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class)), notices, mock(PlatformTransactionManager.class));

    private JobPost gig(long id) {
        JobPost j = JobPost.builder().id(id).status(JobStatus.IN_PROGRESS).acceptedApplicationId(id + 100)
            .arrivedAt(ManilaTime.now().minusDays(4)).build();
        when(jobs.findByIdForUpdate(id)).thenReturn(Optional.of(j));
        when(applications.findById(id + 100)).thenReturn(Optional.of(Application.builder().id(id + 100).job(j).build()));
        return j;
    }

    @Test
    void oneBadGigDoesNotStopTheRest() {
        JobPost bad = gig(1), good = gig(2);
        when(jobs.findDueForAutoCompleteIds(any(), any())).thenReturn(List.of(1L, 2L));
        doThrow(new IllegalStateException("boom")).when(completion).complete(bad, null);
        service.closeDue();
        verify(completion).complete(good, null);
        verify(notices, times(1)).postGigAutoCompletedNotice(any(), eq(false), eq(false));
    }

    @Test
    void aClientWhoObjectedInTheMeantimeKeepsItOpen() {
        gig(1).setNotFinishedAt(ManilaTime.now());
        when(jobs.findDueForAutoCompleteIds(any(), any())).thenReturn(List.of(1L));
        service.closeDue();
        verifyNoInteractions(completion, notices);
    }
}
