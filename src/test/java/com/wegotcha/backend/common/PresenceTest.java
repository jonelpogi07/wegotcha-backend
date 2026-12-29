package com.wegotcha.backend.common;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class PresenceTest {
    private final User ana = User.builder().id(987654321L).build();

    @BeforeEach
    void loggedIn() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("me", null, AuthorityUtils.NO_AUTHORITIES));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private Integer after(int minutes) {
        Presence.seen(ana.getId(), Instant.now().minusSeconds(minutes * 60L));
        return Presence.minutesAgo(ana);
    }

    @Test
    void nowThenMinutesThenNothing() {
        assertNull(Presence.minutesAgo(User.builder().id(987654322L).build())); // never seen
        assertEquals(0, after(0));
        assertEquals(0, after(1));
        assertEquals(5, after(5));
        assertEquals(60, after(60));
        assertNull(after(61));
    }

    @Test
    void hiddenWhenSwitchedOffSuspendedOrAdmin() {
        assertEquals(0, after(0));
        ana.setShowActive(false);
        assertNull(after(0));
        ana.setShowActive(true);
        ana.setEnabled(false);
        assertNull(after(0));
        ana.setEnabled(true);
        ana.setRole(Role.ADMIN);
        assertNull(after(0));
    }

    @Test
    void visitorsWhoAreNotLoggedInSeeNothing() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("k", "anon", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertNull(after(0));
        SecurityContextHolder.clearContext();
        assertNull(after(0));
    }
}
