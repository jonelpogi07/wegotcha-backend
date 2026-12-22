package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.Report;
import com.wegotcha.backend.domain.ReportStatus;
import com.wegotcha.backend.domain.TransactionType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.AppealRepository;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.ReportRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GigCoinRefundServiceTest {

    @Mock ReportRepository reportRepo;
    @Mock AppealRepository appealRepo;
    @Mock UserRepository userRepo;
    @Mock JobPostRepository jobRepo;
    @Mock ApplicationRepository applicationRepo;
    @Mock NotificationService notifications;
    @Mock GigCoinLedgerService ledger;
    @InjectMocks GigCoinRefundService service;

    @Test
    void alreadyRefundedReportIsNotPaidAgain() {
        Report report = Report.builder().id(7L).refunded(true).status(ReportStatus.REFUNDED).build();
        when(reportRepo.findByIdForUpdate(7L)).thenReturn(Optional.of(report));

        service.refund(report);

        verifyNoInteractions(ledger);
        verify(reportRepo, never()).save(any());
    }

    @Test
    void firstRefundCreditsTheReporterOnce() {
        User reporter = User.builder().id(3L).firstName("Re").lastName("Porter").gigCoins(0).build();
        Report report = Report.builder().id(8L).reporter(reporter).refunded(false)
            .status(ReportStatus.PENDING).build();
        when(reportRepo.findByIdForUpdate(8L)).thenReturn(Optional.of(report));
        when(userRepo.findByIdForUpdate(3L)).thenReturn(Optional.of(reporter));

        service.refund(report);
        service.refund(report);

        verify(ledger, org.mockito.Mockito.times(1)).creditUser(eq(reporter), eq(1),
            eq(TransactionType.REPORT_REFUND), anyString(), any(), anyString());
        assertTrue(report.getRefunded());
        verify(notifications, org.mockito.Mockito.times(1)).notify(eq(reporter), org.mockito.ArgumentMatchers.isNull(),
            eq(com.wegotcha.backend.domain.NotificationType.WALLET), anyString(), anyString(),
            org.mockito.ArgumentMatchers.isNull(), eq("gigcoin-refund:8"));
    }

    @Test
    void refundNotifiesTheReporterWithTheGigLink() {
        User reporter = User.builder().id(3L).gigCoins(0).build();
        var job = com.wegotcha.backend.domain.JobPost.builder().id(40L).title("Fix sink").build();
        // An application means a report thread exists; the refund no longer writes a hidden system row there.
        Report report = Report.builder().id(9L).reporter(reporter).job(job)
            .application(com.wegotcha.backend.domain.Application.builder().id(5L).build())
            .refunded(false).status(ReportStatus.PENDING).build();
        when(reportRepo.findByIdForUpdate(9L)).thenReturn(Optional.of(report));
        when(userRepo.findByIdForUpdate(3L)).thenReturn(Optional.of(reporter));

        service.refund(report);

        verify(notifications).notify(eq(reporter), org.mockito.ArgumentMatchers.isNull(),
            eq(com.wegotcha.backend.domain.NotificationType.WALLET), eq("GigCoins refunded"),
            eq("1 GigCoin was refunded to your wallet for \"Fix sink\"."), eq("/jobs/40"), eq("gigcoin-refund:9"));
    }

    /** A paid service booking: the client (3) paid 25, the provider's application ended in appStatus. */
    private void refundService(com.wegotcha.backend.domain.JobStatus jobStatus,
                               com.wegotcha.backend.domain.ApplicationStatus appStatus, User reporter, User client) {
        var app = com.wegotcha.backend.domain.Application.builder().id(5L).status(appStatus).build();
        var job = com.wegotcha.backend.domain.JobPost.builder().id(40L).poster(client).status(jobStatus)
            .sourceType(com.wegotcha.backend.domain.GigSourceType.SERVICE).gigPostCost(25).screeningFeePaid(0)
            .acceptedApplicationId(5L).build();
        Report report = Report.builder().id(9L).reporter(reporter).job(job).application(app)
            .refunded(false).status(ReportStatus.PENDING).build();
        when(reportRepo.findByIdForUpdate(9L)).thenReturn(Optional.of(report));
        org.mockito.Mockito.lenient().when(userRepo.findByIdForUpdate(reporter.getId())).thenReturn(Optional.of(reporter));
        service.refund(report);
        assertTrue(report.getRefunded());
    }

    private void verifyPaid(User to, int amount) {
        verify(ledger).creditUser(eq(to), eq(amount), eq(TransactionType.REPORT_REFUND), anyString(), any(), anyString());
    }

    private final User client = User.builder().id(3L).gigCoins(0).build();

    @Test
    void providerNoShowGivesBackWhatTheClientPaid() {
        refundService(com.wegotcha.backend.domain.JobStatus.IN_PROGRESS,
            com.wegotcha.backend.domain.ApplicationStatus.ACCEPTED, client, client);
        verifyPaid(client, 25);
    }

    @Test
    void providerWhoBackedOutAfterAcceptingAlsoGivesItBack() {
        refundService(com.wegotcha.backend.domain.JobStatus.CANCELLED,
            com.wegotcha.backend.domain.ApplicationStatus.CANCELLED, client, client);
        verifyPaid(client, 25);
    }

    @Test
    void clientWhoCancelledTheBookingThemselvesGetsNothingByReporting() {
        refundService(com.wegotcha.backend.domain.JobStatus.CANCELLED,
            com.wegotcha.backend.domain.ApplicationStatus.ACCEPTED, client, client);
        verifyNoInteractions(ledger);
    }

    @Test
    void providerReportingTheClientDoesNotGetTheClientsFee() {
        User provider = User.builder().id(4L).gigCoins(0).build();
        refundService(com.wegotcha.backend.domain.JobStatus.IN_PROGRESS,
            com.wegotcha.backend.domain.ApplicationStatus.ACCEPTED, provider, client);
        verifyPaid(provider, 1);
    }
}
