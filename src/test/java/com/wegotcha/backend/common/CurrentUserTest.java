package com.wegotcha.backend.common;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CurrentUserTest {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void requireNonAdminRejectsAdminAccountsWithForbiddenStatus() {
        UserRepository userRepository = mock(UserRepository.class);
        User admin = User.builder().email("admin@example.test").role(Role.ADMIN).build();
        when(userRepository.findByEmail(admin.getEmail())).thenReturn(Optional.of(admin));
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(admin.getEmail(), null, List.of()));

        ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> new CurrentUser(userRepository).requireNonAdmin());

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals(
            "Admin accounts can only use the Admin portal",
            exception.getReason());
    }

    @Test
    void requireNonAdminReturnsRegularUsers() {
        UserRepository userRepository = mock(UserRepository.class);
        User user = User.builder().email("user@example.test").role(Role.USER).build();
        when(userRepository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(user.getEmail(), null, List.of()));

        assertSame(user, new CurrentUser(userRepository).requireNonAdmin());
    }
}
