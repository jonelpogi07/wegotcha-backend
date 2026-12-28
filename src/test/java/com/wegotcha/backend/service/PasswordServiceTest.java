package com.wegotcha.backend.service;

import com.wegotcha.backend.common.LoginThrottle;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PasswordServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final EmailCodeService codes = mock(EmailCodeService.class);
    private final LoginThrottle throttle = new LoginThrottle();
    private final PasswordService service = new PasswordService(users, encoder, throttle, audit, codes);
    private final User user = User.builder().id(5L).email("a@example.test").role(Role.USER).enabled(true).tokenVersion(2).build();

    @BeforeEach
    void setUp() {
        user.setPassword(encoder.encode("old-value-1"));
        when(users.findById(5L)).thenReturn(Optional.of(user));
    }

    private static int status(Runnable r) {
        return assertThrows(ResponseStatusException.class, r::run).getStatusCode().value();
    }

    @Test
    void adminResetGivesAWorkingTemporaryPasswordAndSignsOldDevicesOut() {
        for (int i = 0; i < 10; i++) throttle.recordFailure("a@example.test");

        user.setHasPassword(false); // joined with Google

        String temp = service.resetByAdmin(5L);

        assertTrue(user.getHasPassword());
        assertTrue(temp.length() >= 10);
        assertTrue(encoder.matches(temp, user.getPassword()));
        assertEquals(3, user.getTokenVersion());
        assertDoesNotThrow(() -> throttle.checkAllowed("a@example.test"));
        verify(audit).record(eq("RESET_PASSWORD"), eq("USER"), eq(5L), argThat(d -> d == null || !d.contains(temp)));
        assertNotEquals(temp, service.resetByAdmin(5L));
    }

    @Test
    void anotherAdminsPasswordCannotBeReset() {
        user.setRole(Role.ADMIN);
        assertEquals(403, status(() -> service.resetByAdmin(5L)));
        assertTrue(encoder.matches("old-value-1", user.getPassword()));
    }

    @Test
    void anEmailedCodeSetsANewPasswordAndSignsOldDevicesOut() {
        when(users.findFirstByEmailIgnoreCase("A@example.test")).thenReturn(Optional.of(user));
        for (int i = 0; i < 10; i++) throttle.recordFailure("a@example.test");

        assertSame(user, service.resetByCode("A@example.test", "123456", "new-value-1"));

        verify(codes).consume("A@example.test", "123456");
        assertTrue(encoder.matches("new-value-1", user.getPassword()));
        assertEquals(3, user.getTokenVersion());
        assertDoesNotThrow(() -> throttle.checkAllowed("a@example.test"));
    }

    @Test
    void aWrongCodeOrABlockedAccountChangesNothing() {
        when(users.findFirstByEmailIgnoreCase("a@example.test")).thenReturn(Optional.of(user));
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "x")).when(codes).consume("a@example.test", "000000");
        assertEquals(400, status(() -> service.resetByCode("a@example.test", "000000", "new-value-1")));
        user.setEnabled(false);
        assertEquals(400, status(() -> service.resetByCode("a@example.test", "123456", "new-value-1")));
        user.setEnabled(true);
        user.setRole(Role.ADMIN);
        assertEquals(400, status(() -> service.resetByCode("a@example.test", "123456", "new-value-1")));
        assertEquals(400, status(() -> service.resetByCode("nobody@example.test", "123456", "new-value-1")));
        assertTrue(encoder.matches("old-value-1", user.getPassword()));
        assertEquals(2, user.getTokenVersion());
    }

    @Test
    void changingNeedsTheCurrentPassword() {
        assertEquals(400, status(() -> service.change(user, "wrong", "new-value-1")));
        assertEquals(2, user.getTokenVersion());

        service.change(user, "old-value-1", "new-value-1");
        assertTrue(encoder.matches("new-value-1", user.getPassword()));
        assertEquals(3, user.getTokenVersion());
    }

    @Test
    void anEasyNewPasswordIsRefusedBeforeTheCodeIsUsed() {
        assertEquals(400, status(() -> service.resetByCode("a@example.test", "123456", "12345678")));
        verify(codes, never()).consume(any(), any());
        assertEquals(400, status(() -> service.change(user, "old-value-1", "password1")));
        assertTrue(encoder.matches("old-value-1", user.getPassword()));
        assertEquals(2, user.getTokenVersion());
    }

    @Test
    void aNewPasswordMadeFromTheNameOrEmailIsRefused() {
        user.setFirstName("Jonel");
        user.setLastName("Maniego");
        assertEquals(400, status(() -> service.change(user, "old-value-1", "jonel2026")));
        assertEquals(400, status(() -> service.change(user, "old-value-1", "jonelmaniego1")));
        assertTrue(encoder.matches("old-value-1", user.getPassword()));
        assertEquals(400, status(() -> service.resetByCode("bituin@example.test", "123456", "bituin2026")));
        verify(codes, never()).consume(any(), any());
    }

    @Test
    void someoneWithAnEasyPasswordCanStillChangeIt() {
        user.setPassword(encoder.encode("password1"));
        service.change(user, "password1", "tatlong pusa");
        assertTrue(encoder.matches("tatlong pusa", user.getPassword()));
    }

    @Test
    void forgotPasswordNeverChecksTheName() {
        user.setFirstName("Jonel");
        when(users.findFirstByEmailIgnoreCase("a@example.test")).thenReturn(Optional.of(user));
        service.resetByCode("a@example.test", "123456", "jonel2026");
        assertTrue(encoder.matches("jonel2026", user.getPassword()));
    }

    @Test
    void wrongCurrentPasswordsAreLimited() {
        for (int i = 0; i < 10; i++) status(() -> service.change(user, "wrong", "new-value-1"));
        assertEquals(429, status(() -> service.change(user, "old-value-1", "new-value-1")));
    }
}
