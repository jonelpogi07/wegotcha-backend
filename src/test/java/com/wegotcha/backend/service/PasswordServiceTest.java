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
    private final LoginThrottle throttle = new LoginThrottle();
    private final PasswordService service = new PasswordService(users, encoder, throttle, audit);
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

        String temp = service.resetByAdmin(5L);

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
    void changingNeedsTheCurrentPassword() {
        assertEquals(400, status(() -> service.change(user, "wrong", "new-value-1")));
        assertEquals(2, user.getTokenVersion());

        service.change(user, "old-value-1", "new-value-1");
        assertTrue(encoder.matches("new-value-1", user.getPassword()));
        assertEquals(3, user.getTokenVersion());
    }

    @Test
    void wrongCurrentPasswordsAreLimited() {
        for (int i = 0; i < 10; i++) status(() -> service.change(user, "wrong", "new-value-1"));
        assertEquals(429, status(() -> service.change(user, "old-value-1", "new-value-1")));
    }
}
