package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.DeviceLogin;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.DeviceLoginDTO;
import com.wegotcha.backend.repository.DeviceLoginRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DeviceLoginServiceTest {
    private final DeviceLoginRepository logins = mock(DeviceLoginRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DeviceLoginService service = new DeviceLoginService(logins, users);
    private final User juan = User.builder().id(7L).email("j@example.com").role(Role.USER).enabled(true).tokenVersion(3).build();
    private String key;
    private DeviceLogin row;

    @BeforeEach
    void turnedOn() {
        when(logins.save(any())).thenAnswer(i -> i.getArgument(0));
        when(users.findById(7L)).thenReturn(Optional.of(juan));
        DeviceLoginDTO made = service.enable(juan);
        key = made.key();
        ArgumentCaptor<DeviceLogin> saved = ArgumentCaptor.forClass(DeviceLogin.class);
        verify(logins).save(saved.capture());
        row = saved.getValue();
        when(logins.findByKeyHash(row.getKeyHash())).thenReturn(Optional.of(row));
    }

    private void refused(String message) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.login(key));
        assertEquals(401, e.getStatusCode().value());
        assertTrue(e.getReason().contains(message), e.getReason());
    }

    @Test
    void theKeyLogsInItsOwnerAndIsNeverSavedAsIs() {
        assertNotEquals(key, row.getKeyHash());
        row.setLastUsedAt(ManilaTime.now().minusDays(29));
        assertSame(juan, service.login(key));
        assertTrue(row.getLastUsedAt().isAfter(ManilaTime.now().minusMinutes(1))); // each use starts the 30 days again
    }

    @Test
    void anUnknownKeyIsRefused() {
        key = "guess";
        refused("Fingerprint login has ended");
    }

    @Test
    void thirtyDaysWithoutUseEndsIt() {
        row.setLastUsedAt(ManilaTime.now().minusDays(31));
        refused("Fingerprint login has ended");
    }

    @Test
    void aNewPasswordEndsIt() {
        juan.setTokenVersion(4);
        refused("Fingerprint login has ended");
    }

    @Test
    void aSuspendedAccountIsRefused() {
        juan.setEnabled(false);
        refused("not active");
    }

    @Test
    void adminsCannotTurnItOnOrKeepUsingIt() {
        juan.setRole(Role.ADMIN);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.enable(juan)).getStatusCode().value());
        refused("Fingerprint login has ended");
    }

    @Test
    void turningItOffOnlyTouchesYourOwn() {
        service.disable(juan, 5L);
        verify(logins).deleteOwn(5L, 7L);
    }
}
