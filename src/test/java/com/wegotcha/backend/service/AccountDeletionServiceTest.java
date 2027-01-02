package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccountDeletionServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);
    private final StayBookingRepository stays = mock(StayBookingRepository.class);
    private final ReportRepository reports = mock(ReportRepository.class);
    private final AppealRepository appeals = mock(AppealRepository.class);
    private final PushSubscriptionRepository pushes = mock(PushSubscriptionRepository.class);
    private final DevicePushTokenRepository deviceTokens = mock(DevicePushTokenRepository.class);
    private final NotificationMuteRepository mutes = mock(NotificationMuteRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
    private final PropertyRepository properties = mock(PropertyRepository.class);
    private final GigsterServiceRepository gigsterServices = mock(GigsterServiceRepository.class);
    private final IdCheckService idChecks = mock(IdCheckService.class);
    private final GoogleTokens google = mock(GoogleTokens.class);
    private final PhotoUploadService photos = mock(PhotoUploadService.class);
    private final GigcoinTopupRequestRepository topups = mock(GigcoinTopupRequestRepository.class);
    private final PartnerRiderRepository riders = mock(PartnerRiderRepository.class);
    private final DeviceLoginRepository deviceLogins = mock(DeviceLoginRepository.class);
    private final PhoneCodeRepository phoneCodes = mock(PhoneCodeRepository.class);
    private final SavedPinRepository savedPins = mock(SavedPinRepository.class);
    private final AccountDeletionService service = new AccountDeletionService(users, jobs, applications, orders,
        stays, reports, appeals, pushes, deviceTokens, mutes, encoder, audit, ledger, merchants, providers,
        properties, gigsterServices, idChecks, com.wegotcha.backend.support.TestStaff.none(), mock(FavoriteRepository.class), savedPins, google, new com.wegotcha.backend.common.LoginThrottle(), photos,
        topups, riders, deviceLogins, phoneCodes, org.mockito.Mockito.mock(com.wegotcha.backend.repository.OwedFeeRepository.class));

    private User user(Long id) {
        return User.builder().id(id).email("u" + id + "@example.com").password("hash")
            .firstName("Juan").lastName("Cruz").phone("0917000000" + id)
            .profileImage("https://img/1.jpg").bio("hi").homeLat(1.0).homeLng(2.0)
            .gcashAccountName("J").gcashNumber("0917").gcashQrUrl("qr")
            .enabled(true).tokenVersion(2).gigCoins(0).build();
    }

    @Test
    void deleteWrongPasswordReturns403NotLoggingOut() {
        when(encoder.matches("bad", "hash")).thenReturn(false);
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.delete(user(1L), "bad", false));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        verify(users, never()).save(any());
    }

    @Test
    void guessingThePasswordHereStopsToo() {
        for (int i = 0; i < 10; i++) assertThrows(ResponseStatusException.class, () -> service.delete(user(1L), "bad", false));
        when(encoder.matches("pw", "hash")).thenReturn(true);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, assertThrows(ResponseStatusException.class, () -> service.delete(user(1L), "pw", false)).getStatusCode());
    }

    private static GoogleTokens.Account googleAccount(String sub) { return new GoogleTokens.Account(sub, "u1@example.com", "", "", true); }

    @Test
    void aGoogleOnlyPersonDeletesWithAFreshGoogleLoginAndCanJoinAgain() {
        User u = user(1L);
        u.setGoogleSub("g-1");
        u.setHasPassword(false);
        when(google.verifyFresh("tok")).thenReturn(googleAccount("g-1"));
        service.deleteWithGoogle(u, "tok", false);
        assertEquals(false, u.getEnabled());
        assertEquals(null, u.getGoogleSub());
    }

    @Test
    void anotherGoogleAccountCannotDeleteThisOne() {
        User u = user(1L);
        u.setGoogleSub("g-1");
        when(google.verifyFresh("tok")).thenReturn(googleAccount("g-2"));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> service.deleteWithGoogle(u, "tok", false)).getStatusCode());
        u.setGoogleSub(null);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> service.deleteWithGoogle(u, "tok", false)).getStatusCode());
        verify(users, never()).save(any());
    }

    @Test
    void deleteWithBalanceBlocked() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        User u = user(1L);
        u.setGigCoins(5);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.delete(u, "pw", false));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
    }

    @Test
    void deleteWithActiveOrderBlocked() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(orders.existsActiveForUser(eq(1L), anyCollection())).thenReturn(true);
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.delete(user(1L), "pw", false));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
    }

    @Test
    void deleteWithPendingStayBlocked() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(stays.existsActiveForUser(eq(1L), anyCollection())).thenReturn(true);
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.delete(user(1L), "pw", false));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(stays).existsActiveForUser(eq(1L), argThat(list -> list.contains(StayStatus.PENDING) && list.contains(StayStatus.AWAITING_PAYMENT)));
    }

    @Test
    void deleteWithOpenReportBlocked() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(reports.existsOpenForUser(eq(1L), anyCollection())).thenReturn(true);
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.delete(user(1L), "pw", false));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
    }

    @Test
    void deleteSuccessAnonymizesAndDisables() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(encoder.encode(anyString())).thenReturn("new-hash");
        User u = user(1L);
        PushSubscription sub = PushSubscription.builder().id(4L).endpoint("https://push").build();
        when(pushes.findByUserId(1L)).thenReturn(List.of(sub));

        service.delete(u, "pw", false);

        assertEquals("Deleted user", (u.getFirstName() + " " + u.getLastName()));
        assertEquals("deleted-1@deleted.invalid", u.getEmail());
        assertNull(u.getPhone());
        assertNull(u.getProfileImage());
        assertNull(u.getBio());
        assertNull(u.getHomeLat());
        assertNull(u.getHomeLng());
        assertFalse(u.hasGcash());
        assertNull(u.getGcashNumber());
        assertEquals(false, u.getEnabled());
        assertEquals(3, u.getTokenVersion());
        verify(users).save(u);
        verify(pushes).delete(sub);
        verify(audit).record(eq("DELETE_ACCOUNT"), eq("USER"), eq(1L), anyString());
    }

    @Test
    void deleteTwoUsersPlaceholderEmailsDistinct() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(encoder.encode(anyString())).thenReturn("new-hash");
        User a = user(1L);
        User b = user(2L);
        service.delete(a, "pw", false);
        service.delete(b, "pw", false);
        assertEquals("deleted-1@deleted.invalid", a.getEmail());
        assertEquals("deleted-2@deleted.invalid", b.getEmail());
        assertNotEquals(a.getEmail(), b.getEmail());
        assertNull(a.getPhone());
        assertNull(b.getPhone());
    }

    @Test
    void deleteWithBalanceAndForfeitDebitsCoinsAndProceeds() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(encoder.encode(anyString())).thenReturn("new-hash");
        User u = user(1L);
        u.setGigCoins(2);
        service.delete(u, "pw", true);
        verify(ledger).debitUser(eq(u), eq(2), eq(TransactionType.ADMIN_ADJUSTMENT), anyString(), isNull(), anyString());
        assertEquals(false, u.getEnabled());
    }

    @Test
    void deletesDeviceTokensAndMutes() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(encoder.encode(anyString())).thenReturn("new-hash");

        service.delete(user(1L), "pw", false);

        verify(deviceTokens).deleteByUserId(1L);
        verify(mutes).deleteByUserId(1L);
        verify(savedPins).deleteByUserId(1L);
    }

    @Test
    void deleteDeactivatesOwnedListings() {
        when(encoder.matches("pw", "hash")).thenReturn(true);
        when(encoder.encode(anyString())).thenReturn("new-hash");
        Merchant m = new Merchant();
        m.setIsActive(true);
        ServiceProvider sp = new ServiceProvider();
        sp.setIsActive(true);
        Property p = new Property();
        p.setIsActive(true);
        GigsterService g = new GigsterService();
        g.setIsActive(true);
        when(merchants.findByOwnerId(1L)).thenReturn(java.util.Optional.of(m));
        when(providers.findByOwnerId(1L)).thenReturn(java.util.Optional.of(sp));
        when(properties.findByOwnerIdOrderByIdDesc(1L)).thenReturn(List.of(p));
        when(gigsterServices.findByOwnerIdOrderBySortOrderAscIdAsc(1L)).thenReturn(List.of(g));

        service.delete(user(1L), "pw", false);

        assertFalse(m.getIsActive());
        assertFalse(sp.getIsActive());
        assertFalse(p.getIsActive());
        assertFalse(g.getIsActive());
    }
}
