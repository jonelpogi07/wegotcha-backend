package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

class JobCompletionServiceTest {
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
    private final ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final JobCompletionService svc = new JobCompletionService(jobs, users, merchants, providers, ledger, settings, applications);

    private final User owner = User.builder().id(5L).gigCoins(100).build();
    private final User client = User.builder().id(9L).completedGigs(0).build();
    private final Merchant merchant = Merchant.builder().id(7L).owner(owner).name("Ana Store")
        .completionGigCoinsDeduction(3).build();

    private JobPost gig() {
        JobPost j = JobPost.builder().id(70L).poster(client).status(JobStatus.IN_PROGRESS).arrivedAt(com.wegotcha.backend.common.ManilaTime.now())
            .sourceType(GigSourceType.MERCHANT).targetProviderId(7L).build();
        when(merchants.findByIdForUpdate(7L)).thenReturn(Optional.of(merchant));
        when(users.findByIdForUpdate(5L)).thenReturn(Optional.of(owner));
        when(users.findByIdForUpdate(9L)).thenReturn(Optional.of(client));
        return j;
    }

    @Test
    void legacyMerchantGigChargesFixedDeduction() {
        JobPost j = gig();
        svc.complete(j, null);
        verify(ledger).chargeFee(eq(owner), eq(3), eq(TransactionType.COMPLETION_DEDUCTION_MERCHANT), anyString(), eq(j), anyString());
    }

    private JobPost serviceGig(Integer percent, double amount) {
        ServiceProvider sp = ServiceProvider.builder().id(8L).owner(owner).name("Sam").completionFeePercent(percent).build();
        when(providers.findByIdForUpdate(8L)).thenReturn(Optional.of(sp));
        when(users.findByIdForUpdate(5L)).thenReturn(Optional.of(owner));
        when(users.findByIdForUpdate(9L)).thenReturn(Optional.of(client));
        return JobPost.builder().id(71L).poster(client).status(JobStatus.IN_PROGRESS).arrivedAt(com.wegotcha.backend.common.ManilaTime.now())
            .sourceType(GigSourceType.SERVICE).targetProviderId(8L).amount(amount).build();
    }

    @Test
    void serviceGigChargesPercentOfAmountRoundedUp() {
        JobPost j = serviceGig(15, 333.0); // 49.95 -> 50
        svc.complete(j, null);
        verify(ledger).chargeFee(eq(owner), eq(50), eq(TransactionType.COMPLETION_DEDUCTION_SERVICE), anyString(), eq(j), anyString());
    }

    @Test
    void partialGigsterBookingFeeNotifiesTheGigsterThroughTheRealLedger() {
        NotificationService notifications = mock(NotificationService.class);
        JobCompletionService real = new JobCompletionService(jobs, users, merchants, providers,
            new GigCoinLedgerService(users, mock(GigCoinTransactionRepository.class), notifications, org.mockito.Mockito.mock(com.wegotcha.backend.repository.OwedFeeRepository.class), org.mockito.Mockito.mock(com.wegotcha.backend.repository.JobPostRepository.class)), settings, mock(ApplicationRepository.class));
        JobPost j = booking(10); // fee is 80, balance 10
        WalletStub.withCoins(users, users.findByIdForUpdate(11L).orElseThrow());

        real.complete(j, null);

        verify(notifications).notify(any(User.class), isNull(), eq(NotificationType.WALLET), eq("GigCoins deducted"),
            eq("10 GigCoins: Gigster fee for gig #72 (partial - insufficient balance). Balance: 0."), eq("/top-up"), isNull());
    }

    @Test
    void serviceGigUsesTheSavedServiceFee() {
        JobPost j = serviceGig(10, 400.0);
        j.setPlatformFeePercent(10);
        j.setPlatformFee(46.0);
        svc.complete(j, null);
        verify(ledger).chargeFee(eq(owner), eq(46), eq(TransactionType.COMPLETION_DEDUCTION_SERVICE), anyString(), eq(j), anyString());
    }

    @Test
    void serviceGigDefaultsToTenPercent() {
        JobPost j = serviceGig(null, 500.0);
        svc.complete(j, null);
        verify(ledger).chargeFee(eq(owner), eq(50), eq(TransactionType.COMPLETION_DEDUCTION_SERVICE), anyString(), eq(j), anyString());
    }

    private JobPost booking(int gigsterCoins) {
        User gigster = User.builder().id(11L).gigCoins(gigsterCoins).completedGigs(0).build();
        SystemSettings s = SystemSettings.builder().build();
        when(settings.getOrCreate()).thenReturn(s);
        when(users.findByIdForUpdate(11L)).thenReturn(Optional.of(gigster));
        when(users.findByIdForUpdate(9L)).thenReturn(Optional.of(client));
        return JobPost.builder().id(72L).poster(client).status(JobStatus.IN_PROGRESS).arrivedAt(com.wegotcha.backend.common.ManilaTime.now())
            .sourceType(GigSourceType.STANDARD).targetGigsterId(11L).amount(800.0).gigsterFee(80).build();
    }

    @Test
    void gigsterBookingChargesTheGigsterTheSettingsFeeOnceAndNotTheBooker() {
        JobPost j = booking(100);
        User gigster = users.findByIdForUpdate(11L).get();
        svc.complete(j, null);
        svc.complete(j, null);
        verify(ledger, times(1)).chargeFee(any(), anyInt(), any(), anyString(), any(), anyString());
        verify(ledger).chargeFee(eq(gigster), eq(80), eq(TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING), anyString(), eq(j), anyString());
    }

    @Test
    void regularGigChargesTheAcceptedApplicantTheSettingsFee() {
        JobPost j = booking(100);
        j.setTargetGigsterId(null);
        User gigster = users.findByIdForUpdate(11L).get();
        when(applications.findFirstByJobIdAndStatus(72L, ApplicationStatus.ACCEPTED))
            .thenReturn(Optional.of(Application.builder().applicant(gigster).build()));
        svc.complete(j, null);
        verify(ledger).chargeFee(eq(gigster), eq(80), any(), anyString(), eq(j), anyString());
        assertEquals(1, gigster.getCompletedGigs());
        assertEquals(1, client.getCompletedGigs());
    }

    @Test
    void gigsterBookingWithShortBalanceStillCompletesAndTheLedgerKeepsTheRest() {
        JobPost j = booking(10);
        svc.complete(j, null);
        verify(ledger).chargeFee(any(), eq(80), eq(TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING), anyString(), eq(j), anyString());
    }

    @Test
    void completingTwiceChargesOnce() {
        JobPost j = gig();
        svc.complete(j, null);
        svc.complete(j, null);
        verify(ledger, times(1)).chargeFee(any(), anyInt(), any(), anyString(), any(), anyString());
    }

    @Test
    void aGigCannotBeCompletedBeforeTheArrivalCodeIsUsed() {
        JobPost j = booking(100);
        j.setArrivedAt(null);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> svc.complete(j, null));
        org.junit.jupiter.api.Assertions.assertEquals(JobStatus.IN_PROGRESS, j.getStatus());
        verifyNoInteractions(ledger);
    }
}
