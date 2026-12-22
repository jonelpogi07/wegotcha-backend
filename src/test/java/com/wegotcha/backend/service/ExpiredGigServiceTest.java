package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExpiredGigServiceTest {
    private final JobPostRepository jobRepo = mock(JobPostRepository.class);
    private final ApplicationRepository appRepo = mock(ApplicationRepository.class);
    private final GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
    private final ChatNotificationService chat = mock(ChatNotificationService.class);
    private final ExpiredGigService service =
        new ExpiredGigService(jobRepo, appRepo, ledger, mock(SystemSettingsService.class), chat);

    private JobPost gig() {
        return JobPost.builder().id(26L).poster(User.builder().id(20L).build()).gigPostCost(5)
            .status(JobStatus.OPEN).scheduledAt(LocalDateTime.now().minusHours(1)).build();
    }

    @Test
    void closesPastDueGigAndRefundsWhenNobodyApplied() {
        JobPost j = gig();
        when(jobRepo.findByStatusAndScheduledAtBefore(eq(JobStatus.OPEN), any())).thenReturn(List.of(j));
        when(appRepo.findByJobId(26L)).thenReturn(List.of());

        service.closePastDueGigs();

        assertEquals(JobStatus.CANCELLED, j.getStatus());
        verify(ledger).creditUser(any(), eq(5), eq(TransactionType.GIG_CANCEL_REFUND), anyString(), eq(j), anyString());
        verify(chat, never()).postGigExpiredNotice(any());
        verify(chat).postGigExpiredNoticeToPoster(j);
    }

    @Test
    void expiredServiceBookingRefundsEvenThoughTheProviderHoldsARequest() {
        JobPost j = gig();
        j.setSourceType(com.wegotcha.backend.domain.GigSourceType.SERVICE);
        j.setTargetProviderId(3L);
        Application a = Application.builder().id(7L).job(j).build();
        when(jobRepo.findByStatusAndScheduledAtBefore(eq(JobStatus.OPEN), any())).thenReturn(List.of(j));
        when(appRepo.findByJobId(26L)).thenReturn(List.of(a));

        service.closePastDueGigs();

        verify(ledger).creditUser(any(), eq(5), eq(TransactionType.GIG_CANCEL_REFUND), anyString(), eq(j), anyString());
    }

    @Test
    void closesAndNotifiesApplicantsWithoutRefund() {
        JobPost j = gig();
        Application a = Application.builder().id(7L).job(j).build();
        when(jobRepo.findByStatusAndScheduledAtBefore(eq(JobStatus.OPEN), any())).thenReturn(List.of(j));
        when(appRepo.findByJobId(26L)).thenReturn(List.of(a));

        service.closePastDueGigs();

        assertEquals(JobStatus.CANCELLED, j.getStatus());
        verify(chat).postGigExpiredNotice(a);
        verifyNoInteractions(ledger);
    }
}
