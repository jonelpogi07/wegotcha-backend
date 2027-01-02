package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.RegisterRequest;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.security.JwtService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthControllerTest {
    private static final com.wegotcha.backend.service.EmailCodeService emailCodes = mock(com.wegotcha.backend.service.EmailCodeService.class);

    @Test
    void registerWorksWithoutPin() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder);
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(encoder.encode(anyString())).thenReturn("hash");

        controller.register(registerRequest());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertEquals(null, saved.getValue().getHomeLat());
        assertEquals(null, saved.getValue().getHomeLng());
        assertEquals("Anupul", saved.getValue().getBarangay());
        assertEquals(0, saved.getValue().getGigCoins()); // the free coins come with the approved ID
    }

    @Test
    void tenWrongPasswordsLockTheAccountButOtherAccountsStillLogIn() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder);
        User victim = User.builder().id(1L).email("a@example.com").password("hash").build();
        when(users.findFirstByEmailIgnoreCase("a@example.com")).thenReturn(java.util.Optional.of(victim));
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
        AuthController controller = controller(users, encoder);
        User u = User.builder().id(1L).email("a@example.com").password("hash").build();
        when(users.findFirstByEmailIgnoreCase("a@example.com")).thenReturn(java.util.Optional.of(u));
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

    @Test
    void oneNumberIsOneAccountHoweverItIsTyped() {
        UserRepository users = mock(UserRepository.class);
        AuthController controller = controller(users, mock(PasswordEncoder.class));
        controller.register(registerRequest());
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertEquals("09171234567", saved.getValue().getPhone());

        when(users.existsByPhone("09171234567")).thenReturn(true);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> controller.register(registerRequest())).getStatusCode().value());
    }

    private static AuthController controller(UserRepository users, PasswordEncoder encoder) {
        JwtService jwt = mock(JwtService.class);
        when(jwt.issue(any())).thenReturn("token");
        when(jwt.getExpiryMs(any())).thenReturn(1000L);
        return new AuthController(users, encoder, jwt, new com.wegotcha.backend.common.LoginThrottle(), emailCodes, mock(com.wegotcha.backend.service.PasswordService.class), mock(com.wegotcha.backend.service.GoogleLoginService.class));
    }

    private static RegisterRequest registerRequest() {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("new@example.com");
        req.setPhone("+639171234567");
        req.setPassword("new-value-1");
        req.setFirstName("New");
        req.setLastName("User");
        req.setBarangay("Anupul");
        req.setCity("Bamban");
        req.setEmailCode("123456");
        req.setBirthDate(com.wegotcha.backend.common.ManilaTime.today().minusYears(18));
        req.setAcceptedTermsVersion(com.wegotcha.backend.common.LegalConstants.CURRENT_LEGAL_VERSION);
        return req;
    }

    @Test
    void anAppWithThePreviousTermsCanStillSignUpAndIsAskedAgainLater() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder);
        when(encoder.encode(anyString())).thenReturn("hash");
        RegisterRequest req = registerRequest();
        req.setAcceptedTermsVersion(com.wegotcha.backend.common.LegalConstants.PREVIOUS_LEGAL_VERSION);

        controller.register(req);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertEquals(com.wegotcha.backend.common.LegalConstants.PREVIOUS_LEGAL_VERSION, saved.getValue().getAcceptedTermsVersion());
    }

    @Test
    void aWrongEmailCodeMakesNoAccountAndIsCheckedLast() {
        UserRepository users = mock(UserRepository.class);
        com.wegotcha.backend.service.EmailCodeService codes = mock(com.wegotcha.backend.service.EmailCodeService.class);
        AuthController controller = new AuthController(users, mock(PasswordEncoder.class), mock(JwtService.class),
            new com.wegotcha.backend.common.LoginThrottle(), codes, mock(com.wegotcha.backend.service.PasswordService.class), mock(com.wegotcha.backend.service.GoogleLoginService.class));
        org.mockito.Mockito.doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "wrong"))
            .when(codes).consume("new@example.com", "123456");
        assertThrows(ResponseStatusException.class, () -> controller.register(registerRequest()));
        verify(users, never()).save(any());

        org.mockito.Mockito.clearInvocations(codes);
        when(users.existsByPhone("09171234567")).thenReturn(true);
        assertThrows(ResponseStatusException.class, () -> controller.register(registerRequest()));
        verify(codes, never()).consume(any(), any()); // a used number must not use up the code
    }

    @Test
    void anEasyPasswordMakesNoAccountAndKeepsTheCode() {
        UserRepository users = mock(UserRepository.class);
        com.wegotcha.backend.service.EmailCodeService codes = mock(com.wegotcha.backend.service.EmailCodeService.class);
        AuthController controller = new AuthController(users, mock(PasswordEncoder.class), mock(JwtService.class),
            new com.wegotcha.backend.common.LoginThrottle(), codes, mock(com.wegotcha.backend.service.PasswordService.class), mock(com.wegotcha.backend.service.GoogleLoginService.class));
        RegisterRequest req = registerRequest();
        req.setFirstName("Jonel");
        for (String easy : new String[]{"12345678", "jonel2026"}) {
            req.setPassword(easy);
            ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.register(req));
            assertEquals(400, e.getStatusCode().value());
            assertEquals("This password is too easy to guess. Try a few words together.", e.getReason());
        }
        verify(codes, never()).consume(any(), any());
        verify(users, never()).save(any());
    }

    @Test
    void onlyAdultsCanSignUp() {
        UserRepository users = mock(UserRepository.class);
        AuthController controller = controller(users, mock(PasswordEncoder.class));
        java.time.LocalDate today = com.wegotcha.backend.common.ManilaTime.today();
        RegisterRequest req = registerRequest();
        for (java.time.LocalDate tooYoung : new java.time.LocalDate[]{today.minusYears(18).plusDays(1), today.plusYears(1)}) {
            req.setBirthDate(tooYoung);
            ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.register(req));
            assertEquals(400, e.getStatusCode().value());
            assertEquals("You must be 18 or older to use wegotcha.", e.getReason());
        }
        req.setAdult(true);
        req.setBirthDate(today.minusYears(17));
        assertThrows(ResponseStatusException.class, () -> controller.register(req)); // a real date beats the tick
        req.setBirthDate(null);
        req.setAdult(false);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.register(req));
        assertEquals(400, e.getStatusCode().value());
        assertEquals("Confirm that you are 18 or older.", e.getReason());
        verify(users, never()).save(any());
    }

    @Test
    void registerMissingTermsVersionReturns400() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuthController controller = controller(users, encoder);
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
        AuthController controller = controller(users, encoder);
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
        AuthController controller = controller(users, encoder);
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
        AuthController controller = controller(users, encoder);
        User deleted = User.builder().id(1L).email("deleted-1@deleted.invalid").password("hash")
            .enabled(false).build();
        when(users.findFirstByEmailIgnoreCase("deleted-1@deleted.invalid")).thenReturn(java.util.Optional.of(deleted));
        when(encoder.matches(anyString(), eq("hash"))).thenReturn(true);
        com.wegotcha.backend.dto.LoginRequest req = new com.wegotcha.backend.dto.LoginRequest();
        req.setEmail("deleted-1@deleted.invalid");
        req.setPassword("pw-123456");

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.login(req));

        assertEquals(401, e.getStatusCode().value());
    }

    @Test
    void theShortSignUpNeedsOnlyTheAgeTick() {
        for (String empty : new String[]{null, " "}) {
            UserRepository users = mock(UserRepository.class);
            RegisterRequest req = registerRequest();
            req.setPhone(empty);
            req.setBirthDate(null);
            req.setBarangay(null);
            req.setCity(null);
            req.setAdult(true);

            controller(users, mock(PasswordEncoder.class)).register(req);

            ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
            verify(users).save(saved.capture());
            assertEquals(null, saved.getValue().getPhone()); // never "", which only one account could have
            verify(users, never()).existsByPhone(any());
        }
    }
}
