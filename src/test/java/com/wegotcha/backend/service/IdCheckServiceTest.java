package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class IdCheckServiceTest {
    private static final LocalDate ADULT = LocalDate.of(1998, 3, 5);
    private final IdCheckRepository checks = mock(IdCheckRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final CloudinaryService cloudinary = mock(CloudinaryService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
    private final GigCoinTransactionRepository transactions = mock(GigCoinTransactionRepository.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final IdCheckService service = service("test-key");
    private final MockMultipartFile idPhoto = new MockMultipartFile("idPhoto", new byte[]{1});
    private final MockMultipartFile selfie = new MockMultipartFile("selfie", new byte[]{2});
    private final User juan = User.builder().id(1L).firstName("Juan").lastName("Dela Peña").phoneVerified(true).build();
    private final User admin = User.builder().id(99L).role(Role.ADMIN).build();

    private IdCheckService service(String key) {
        return new IdCheckService(checks, users, cloudinary, notifications, ledger, transactions, settings, currentUser, key);
    }

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(juan);
        when(currentUser.get()).thenReturn(admin);
        when(cloudinary.uploadPrivate(idPhoto)).thenReturn("id-photo");
        when(cloudinary.uploadPrivate(selfie)).thenReturn("selfie-photo");
        when(checks.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(juan));
        when(users.findByRole(Role.ADMIN)).thenReturn(List.of(admin));
        when(settings.getNewAccountFreeGigCoins()).thenReturn(100);
    }

    private IdCheck submitted(User user, String number, LocalDate birthDate) {
        when(currentUser.requireNonAdmin()).thenReturn(user);
        clearInvocations(checks);
        service.submit(IdType.DRIVERS_LICENSE, number, birthDate, true, idPhoto, selfie);
        ArgumentCaptor<IdCheck> saved = ArgumentCaptor.forClass(IdCheck.class);
        verify(checks).saveAndFlush(saved.capture());
        IdCheck c = saved.getValue();
        c.setId(7L);
        when(checks.findByIdForUpdate(7L)).thenReturn(Optional.of(c));
        return c;
    }

    private static void refused(int status, String part, org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(status, e.getStatusCode().value());
        assertTrue(e.getReason().contains(part), e.getReason());
    }

    @Test
    void sendingAnIdWaitsForAnAdminAndTellsThem() {
        IdCheck c = submitted(juan, "N01-12-345678", ADULT);
        assertEquals(IdCheckStatus.PENDING, c.getStatus());
        assertEquals("N0112345678", c.getIdNumber());
        assertEquals("id-photo", c.getIdPhoto());
        assertEquals("selfie-photo", c.getSelfiePhoto());
        assertFalse(c.getIdCode().contains("345678"));
        verify(notifications).notify(eq(admin), eq(juan), any(), eq("New ID to review"), any(), eq("/admin?tab=ids"), any());
    }

    @Test
    void theSamePersonAndNumberGiveTheSameCodesHoweverTheyAreTyped() {
        IdCheck a = submitted(juan, "N01-12-345678", ADULT);
        IdCheck b = submitted(User.builder().id(2L).firstName("JUAN ").lastName("dela pena").build(), "n01 12 345678", ADULT);
        IdCheck other = submitted(User.builder().id(3L).firstName("Juan").lastName("Dela Peña").build(), "P1234567", ADULT.plusDays(1));
        assertEquals(a.getIdCode(), b.getIdCode());
        assertEquals(a.getPersonCode(), b.getPersonCode());
        assertNotEquals(a.getIdCode(), other.getIdCode());
        assertNotEquals(a.getPersonCode(), other.getPersonCode());
    }

    @Test
    void refusesMinorsMissingConsentAndIdsUsedElsewhereBeforeUploadingAnything() {
        refused(400, "18 or older", () -> service.submit(IdType.PASSPORT, "P1234567", ManilaTime.today().minusYears(18).plusDays(1), true, idPhoto, selfie));
        refused(400, "Agree", () -> service.submit(IdType.PASSPORT, "P1234567", ADULT, false, idPhoto, selfie));
        refused(400, "ID number", () -> service.submit(IdType.PASSPORT, " - 12", ADULT, true, idPhoto, selfie));
        when(checks.usedOnAnotherAccount(any(), eq(1L))).thenReturn(true);
        refused(409, "already used on another account", () -> service.submit(IdType.PASSPORT, "P1234567", ADULT, true, idPhoto, selfie));
        refused(503, "not open yet", () -> service("").submit(IdType.PASSPORT, "P1234567", ADULT, true, idPhoto, selfie));
        verify(cloudinary, never()).uploadPrivate(any());
    }

    @Test
    void aFailedSelfieUploadLeavesNoIdPhotoBehind() {
        when(cloudinary.uploadPrivate(selfie)).thenThrow(new IllegalStateException("down"));
        assertThrows(IllegalStateException.class, () -> service.submit(IdType.PASSPORT, "P1234567", ADULT, true, idPhoto, selfie));
        verify(cloudinary).deletePrivate("id-photo");
        verify(checks, never()).saveAndFlush(any());
    }

    @Test
    void approvingOpensEarningGivesTheFreeCoinsAndForgetsTheNumber() {
        IdCheck c = submitted(juan, "P1234567", ADULT);
        service.approve(7L);
        assertNotNull(juan.getIdVerifiedAt());
        assertNull(c.getIdNumber());
        assertNull(c.getBirthDate());
        assertNotNull(c.getIdCode());
        assertEquals("id-photo", c.getIdPhoto()); // the sweep deletes it, then forgets it
        verify(ledger).creditUser(eq(juan), eq(100), eq(TransactionType.SIGNUP_BONUS), any(), isNull(), any());
        refused(409, "already reviewed", () -> service.approve(7L));
    }

    @Test
    void aReturningPersonGetsNoSecondBonusAndTheAdminSeesTheOldAccount() {
        IdCheck c = submitted(juan, "P1234567", ADULT);
        User gone = User.builder().id(5L).firstName("Deleted").lastName("user").enabled(false).build();
        IdCheck old = IdCheck.builder().id(3L).user(gone).status(IdCheckStatus.APPROVED).idType(IdType.DRIVERS_LICENSE)
            .idCode("other").personCode(c.getPersonCode()).bonusGiven(true).accountDeletedAt(ManilaTime.now()).build();
        when(checks.findMatches(1L, c.getIdCode(), c.getPersonCode())).thenReturn(List.of(old));
        when(checks.findByStatus(eq(IdCheckStatus.PENDING), any())).thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(c)));

        var match = service.list(IdCheckStatus.PENDING, 0).getContent().get(0).matches().get(0);
        assertTrue(match.samePerson());
        assertFalse(match.sameId());
        assertFalse(match.banned()); // deleted, not banned
        service.approve(7L);
        assertNotNull(juan.getIdVerifiedAt());
        verify(ledger, never()).creditUser(any(), anyInt(), any(), any(), any(), any());
        assertTrue(c.getBonusGiven());
    }

    @Test
    void aBannedAccountIsShownAsBanned() {
        IdCheck c = submitted(juan, "P1234567", ADULT);
        User banned = User.builder().id(5L).firstName("Juan").enabled(false).build();
        when(checks.findMatches(any(), any(), any())).thenReturn(List.of(IdCheck.builder().user(banned)
            .status(IdCheckStatus.APPROVED).idCode(c.getIdCode()).personCode("x").build()));
        when(checks.findByStatus(any(), any())).thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(c)));
        assertTrue(service.list(IdCheckStatus.PENDING, 0).getContent().get(0).matches().get(0).banned());
    }

    @Test
    void coinsFromTheOldSignUpCountAsTheBonus() {
        submitted(juan, "P1234567", ADULT);
        when(transactions.existsByUserIdAndTypeAndAmountGreaterThan(1L, TransactionType.SIGNUP_BONUS, 0)).thenReturn(true);
        service.approve(7L);
        verify(ledger, never()).creditUser(any(), anyInt(), any(), any(), any(), any());
        assertNotNull(juan.getIdVerifiedAt());
    }

    @Test
    void aNameChangedAfterSendingCannotBeApproved() {
        submitted(juan, "P1234567", ADULT);
        juan.setFirstName("Pedro");
        refused(409, "changed their name", () -> service.approve(7L));
        assertNull(juan.getIdVerifiedAt());
    }

    @Test
    void rejectingKeepsOnlyTheReason() {
        IdCheck c = submitted(juan, "P1234567", ADULT);
        service.reject(7L, " Photo is blurry ");
        assertEquals("Photo is blurry", c.getReason());
        assertNull(c.getIdNumber());
        assertNull(c.getBirthDate());
        assertNull(c.getIdCode());
        assertNull(c.getPersonCode());
        assertNull(juan.getIdVerifiedAt());
    }

    @Test
    void theSweepForgetsAPhotoOnlyOnceItIsReallyDeleted() {
        IdCheck stuck = IdCheck.builder().id(1L).idPhoto("a").selfiePhoto("b").build();
        IdCheck fine = IdCheck.builder().id(2L).idPhoto("c").selfiePhoto("d").build();
        when(checks.findTop50ByStatusNotAndIdPhotoIsNotNull(IdCheckStatus.PENDING)).thenReturn(List.of(stuck, fine));
        doThrow(new IllegalStateException()).when(cloudinary).deletePrivate("a");
        service.sweep();
        verify(checks, never()).clearPhotos(1L);
        verify(cloudinary).deletePrivate("d");
        verify(checks).clearPhotos(2L);
    }

    @Test
    void deletingTheAccountKeepsApprovedCodesAndDropsTheRest() {
        juan.setIdVerifiedAt(ManilaTime.now());
        IdCheck approved = IdCheck.builder().status(IdCheckStatus.APPROVED).idCode("i").personCode("p").build();
        IdCheck waiting = IdCheck.builder().idNumber("P1").birthDate(ADULT).idCode("i").personCode("p").idPhoto("x").build();
        when(checks.findByUserId(1L)).thenReturn(List.of(approved, waiting));
        service.accountDeleted(juan);
        assertNull(juan.getIdVerifiedAt());
        assertEquals("p", approved.getPersonCode());
        assertNotNull(approved.getAccountDeletedAt());
        assertEquals(IdCheckStatus.REJECTED, waiting.getStatus());
        assertNull(waiting.getIdNumber());
        assertNull(waiting.getPersonCode());
        assertEquals("x", waiting.getIdPhoto()); // still needed by the sweep
    }

    @Test
    void anIdIsNotApprovedBeforeThePhoneNumberIsVerified() {
        IdCheck c = submitted(juan, "N01-12-345678", ADULT);
        juan.setPhoneVerified(null);
        refused(409, "phone number is not verified", () -> service.approve(7L));
        assertEquals(IdCheckStatus.PENDING, c.getStatus());
    }
}
