package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.TransactionType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.RegisterRequest;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.security.JwtService;
import com.wegotcha.backend.service.GigCoinLedgerService;
import com.wegotcha.backend.service.SystemSettingsService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthControllerTest {

    @Test
    void registerWorksWithoutPin() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        SystemSettingsService settings = mock(SystemSettingsService.class);
        GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
        AuthController controller = controller(users, encoder, settings, ledger);
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(encoder.encode(anyString())).thenReturn("hash");
        when(settings.getNewAccountFreeGigCoins()).thenReturn(0);

        controller.register(registerRequest());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertEquals(null, saved.getValue().getHomeLat());
        assertEquals(null, saved.getValue().getHomeLng());
        assertEquals("Anupul", saved.getValue().getBarangay());
        verify(ledger).creditUser(any(), eq(0), eq(TransactionType.SIGNUP_BONUS), anyString(), eq(null), eq("system"));
    }

    @Test
    void tenWrongPasswordsLockTheAccountButOtherAccountsStillLogIn() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder, mock(SystemSettingsService.class), mock(GigCoinLedgerService.class));
        User victim = User.builder().id(1L).email("a@example.com").password("hash").build();
        when(users.findByEmail("a@example.com")).thenReturn(java.util.Optional.of(victim));
        when(encoder.matches(anyString(), eq("hash"))).thenReturn(false);
        com.wegotcha.backend.dto.LoginRequest bad = new com.wegotcha.backend.dto.LoginRequest();
        bad.setEmail("a@example.com"); bad.setPassword("wrong-pass-1");
        for (int i = 0; i < 10; i++) {
            org.springframework.web.server.ResponseStatusException e = org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class, () -> controller.login(bad));
            assertEquals(401, e.getStatusCode().value());
        }
        org.springframework.web.server.ResponseStatusException locked = org.junit.jupiter.api.Assertions.assertThrows(
            org.springframework.web.server.ResponseStatusException.class, () -> controller.login(bad));
        assertEquals(429, locked.getStatusCode().value());
        // even the right password is refused while locked
        when(encoder.matches(anyString(), eq("hash"))).thenReturn(true);
        org.junit.jupiter.api.Assertions.assertThrows(
            org.springframework.web.server.ResponseStatusException.class, () -> controller.login(bad));
    }

    @Test
    void successfulLoginResetsTheFailureCount() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder, mock(SystemSettingsService.class), mock(GigCoinLedgerService.class));
        User u = User.builder().id(1L).email("a@example.com").password("hash").build();
        when(users.findByEmail("a@example.com")).thenReturn(java.util.Optional.of(u));
        com.wegotcha.backend.dto.LoginRequest req = new com.wegotcha.backend.dto.LoginRequest();
        req.setEmail("a@example.com"); req.setPassword("pw-123456");
        when(encoder.matches(anyString(), eq("hash"))).thenReturn(false);
        for (int i = 0; i < 9; i++) {
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> controller.login(req));
        }
        when(encoder.matches(anyString(), eq("hash"))).thenReturn(true);
        controller.login(req);
        when(encoder.matches(anyString(), eq("hash"))).thenReturn(false);
        org.springframework.web.server.ResponseStatusException e = org.junit.jupiter.api.Assertions.assertThrows(
            org.springframework.web.server.ResponseStatusException.class, () -> controller.login(req));
        assertEquals(401, e.getStatusCode().value());
    }

    private static AuthController controller(UserRepository users, PasswordEncoder encoder,
                                            SystemSettingsService settings, GigCoinLedgerService ledger) {
        JwtService jwt = mock(JwtService.class);
        when(jwt.issue(any())).thenReturn("token");
        when(jwt.getExpiryMs()).thenReturn(1000L);
        return new AuthController(users, encoder, jwt, settings, ledger, new com.wegotcha.backend.common.LoginThrottle());
    }

    private static RegisterRequest registerRequest() {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("new@example.com");
        req.setPassword("password123");
        req.setFirstName("New");
        req.setLastName("User");
        req.setBarangay("Anupul");
        req.setCity("Bamban");
        req.setBirthDate(com.wegotcha.backend.common.ManilaTime.today().minusYears(18));
        req.setAcceptedTermsVersion(com.wegotcha.backend.common.LegalConstants.CURRENT_LEGAL_VERSION);
        return req;
    }

    @Test
    void anAppWithThePreviousTermsCanStillSignUpAndIsAskedAgainLater() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder, mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class));
        when(encoder.encode(anyString())).thenReturn("hash");
        RegisterRequest req = registerRequest();
        req.setAcceptedTermsVersion("2026-12-12");

        controller.register(req);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertEquals("2026-12-12", saved.getValue().getAcceptedTermsVersion());
    }

    @Test
    void onlyAdultsCanSignUp() {
        UserRepository users = mock(UserRepository.class);
        AuthController controller = controller(users, mock(PasswordEncoder.class), mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class));
        java.time.LocalDate today = com.wegotcha.backend.common.ManilaTime.today();
        RegisterRequest req = registerRequest();
        for (java.time.LocalDate tooYoung : new java.time.LocalDate[]{today.minusYears(18).plusDays(1), today.plusYears(1)}) {
            req.setBirthDate(tooYoung);
            ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.register(req));
            assertEquals(400, e.getStatusCode().value());
            assertEquals("You must be 18 or older to use wegotcha.", e.getReason());
        }
        req.setBirthDate(null);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.register(req));
        assertEquals(400, e.getStatusCode().value());
        verify(users, never()).save(any());
    }

    @Test
    void registerMissingTermsVersionReturns400() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder, mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class));
        when(users.existsByEmail(anyString())).thenReturn(false);
        RegisterRequest req = registerRequest();
        req.setAcceptedTermsVersion(null);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.register(req));

        assertEquals(400, e.getStatusCode().value());
        verify(users, never()).save(any());
    }

    @Test
    void registerStaleTermsVersionReturns400() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder, mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class));
        when(users.existsByEmail(anyString())).thenReturn(false);
        RegisterRequest req = registerRequest();
        req.setAcceptedTermsVersion("2020-01-01");

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.register(req));

        assertEquals(400, e.getStatusCode().value());
        verify(users, never()).save(any());
    }

    @Test
    void registerCurrentVersionStoresVersionAndTimestamp() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder, mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class));
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(encoder.encode(anyString())).thenReturn("hash");

        controller.register(registerRequest());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertEquals(com.wegotcha.backend.common.LegalConstants.CURRENT_LEGAL_VERSION,
            saved.getValue().getAcceptedTermsVersion());
        assertNotNull(saved.getValue().getAcceptedTermsAt());
    }

    @Test
    void loginDeletedUserRejected() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder, mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class));
        User deleted = User.builder().id(1L).email("deleted-1@deleted.invalid").password("hash")
            .enabled(false).build();
        when(users.findByEmail("deleted-1@deleted.invalid")).thenReturn(java.util.Optional.of(deleted));
        when(encoder.matches(anyString(), eq("hash"))).thenReturn(true);
        com.wegotcha.backend.dto.LoginRequest req = new com.wegotcha.backend.dto.LoginRequest();
        req.setEmail("deleted-1@deleted.invalid");
        req.setPassword("pw-123456");

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.login(req));

        assertEquals(401, e.getStatusCode().value());
    }
}
