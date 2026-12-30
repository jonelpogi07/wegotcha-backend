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
        assertEquals(7 * 60, after(7 * 60));
        assertEquals(3 * 24 * 60, after(3 * 24 * 60));
        assertNull(after(31 * 24 * 60));
    }

    @Test
    void savedTimeCountsAfterARestart() {
        User ben = User.builder().id(987654323L).build();
        assertTrue(Presence.needsSaving(ben));
        ben.setLastSeenAt(ManilaTime.now().minusHours(7));
        assertEquals(7 * 60, Presence.minutesAgo(ben));
        assertTrue(Presence.needsSaving(ben));
        ben.setLastSeenAt(ManilaTime.now().minusMinutes(5));
        assertFalse(Presence.needsSaving(ben));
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
