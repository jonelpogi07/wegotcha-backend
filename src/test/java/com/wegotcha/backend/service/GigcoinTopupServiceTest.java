package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.GigcoinTopupRequest;
import com.wegotcha.backend.domain.TopupStatus;
import com.wegotcha.backend.domain.TransactionType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.CreateTopupRequest;
import com.wegotcha.backend.repository.GigcoinTopupRequestRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GigcoinTopupServiceTest {

    @Mock GigcoinTopupRequestRepository topupRepo;
    @Mock UserRepository userRepo;
    @Mock GigCoinLedgerService ledger;
    @Mock SystemSettingsService settingsService;
    @Mock CurrentUser currentUser;
    @Mock NotificationService notifications;
    @InjectMocks GigcoinTopupService service;

    private static User user(long id, String email) {
        return User.builder().id(id).email(email).gigCoins(0).build();
    }

    @Test
    void approveTwiceCreditsOnce() {
        User admin = user(1L, "admin@test.invalid");
        User target = user(2L, "target@test.invalid");
        GigcoinTopupRequest topup = GigcoinTopupRequest.builder()
            .id(10L).user(target).gigcoinsAmount(50).amountPhp(50)
            .referenceNumber("REF-1").status(TopupStatus.PENDING).build();
        when(currentUser.get()).thenReturn(admin);
        when(topupRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(topup));
        when(userRepo.findByIdForUpdate(2L)).thenReturn(Optional.of(target));
        when(topupRepo.save(any())).thenAnswer(call -> call.getArgument(0));

        service.approve(10L);
        service.approve(10L);

        verify(ledger, times(1)).creditUser(eq(target), eq(50), eq(TransactionType.GCASH_TOPUP),
            anyString(), any(), anyString());
        verify(notifications, times(1)).notify(eq(target), org.mockito.ArgumentMatchers.isNull(),
            eq(com.wegotcha.backend.domain.NotificationType.WALLET), anyString(), anyString(),
            eq("/top-up"), eq("topup-approved:10"));
    }

    @Test
    void rejectNotifiesTheRequester() {
        User target = user(2L, "t@test.invalid");
        GigcoinTopupRequest topup = GigcoinTopupRequest.builder()
            .id(12L).user(target).gigcoinsAmount(5).amountPhp(5)
            .referenceNumber("REF-4").status(TopupStatus.PENDING).build();
        when(currentUser.get()).thenReturn(user(1L, "admin@test.invalid"));
        when(topupRepo.findByIdForUpdate(12L)).thenReturn(Optional.of(topup));
        when(topupRepo.save(any())).thenAnswer(call -> call.getArgument(0));

        service.reject(12L, "Blurry proof");

        verify(notifications).notify(eq(target), org.mockito.ArgumentMatchers.isNull(),
            eq(com.wegotcha.backend.domain.NotificationType.WALLET), eq("Top-up rejected"),
            eq("Your top-up request was rejected. Note: Blurry proof"), eq("/top-up"), eq("topup-rejected:12"));
    }

    @Test
    void rejectThenApproveIsRefused() {
        GigcoinTopupRequest topup = GigcoinTopupRequest.builder()
            .id(11L).user(user(2L, "t@test.invalid")).gigcoinsAmount(5).amountPhp(5)
            .referenceNumber("REF-2").status(TopupStatus.REJECTED).build();
        when(currentUser.get()).thenReturn(user(1L, "admin@test.invalid"));
        when(topupRepo.findByIdForUpdate(11L)).thenReturn(Optional.of(topup));

        assertThrows(ResponseStatusException.class, () -> service.approve(11L));
        verify(ledger, never()).creditUser(any(), any(Integer.class), any(), anyString(), any(), anyString());
    }

    @Test
    void createPricesGigCoinsOnTheServer() {
        User caller = user(3L, "caller@test.invalid");
        when(currentUser.requireNonAdmin()).thenReturn(caller);
        when(settingsService.getGcashGigCoinsPerPhp()).thenReturn(3);
        when(topupRepo.existsByReferenceNumberAndStatusIn(anyString(), anyList())).thenReturn(false);
        when(topupRepo.save(any())).thenAnswer(call -> call.getArgument(0));

        CreateTopupRequest req = new CreateTopupRequest();
        req.setAmountPhp(10);
        req.setGigcoinsAmount(999_999); // ignored: the client must not choose the credit
        req.setReferenceNumber(" 1234 5678-90 "); // the same payment as 1234567890
        service.create(req);

        ArgumentCaptor<GigcoinTopupRequest> saved = ArgumentCaptor.forClass(GigcoinTopupRequest.class);
        verify(topupRepo).save(saved.capture());
        assertEquals(30, saved.getValue().getGigcoinsAmount());
        assertEquals("1234567890", saved.getValue().getReferenceNumber());
        assertEquals(List.of(TopupStatus.PENDING, TopupStatus.APPROVED), topupRepoStatuses());
    }

    @Test
    void aReferenceWithoutNumbersIsRefused() {
        CreateTopupRequest req = new CreateTopupRequest();
        req.setAmountPhp(10);
        req.setReferenceNumber("none");
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> service.create(req)).getStatusCode().value());
        verify(topupRepo, never()).save(any());
    }

    /** The duplicate check must be global, not per user. */
    private List<TopupStatus> topupRepoStatuses() {
        ArgumentCaptor<List<TopupStatus>> captor = ArgumentCaptor.forClass(List.class);
        verify(topupRepo).existsByReferenceNumberAndStatusIn(eq("1234567890"), captor.capture());
        return captor.getValue();
    }
}
