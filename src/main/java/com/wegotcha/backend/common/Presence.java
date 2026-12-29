package com.wegotcha.backend.common;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who is using wegotcha right now. An open app or website asks the server something every 30 seconds.
 * shortcut: kept in memory, so a restart forgets it and it works for one server only; move to a table with a second server.
 */
public final class Presence {
    private static final int NOW_MINUTES = 2, SHOWN_MINUTES = 60;
    private static final Map<Long, Instant> SEEN = new ConcurrentHashMap<>();

    private Presence() {}

    public static void seen(Long userId) {
        seen(userId, Instant.now());
    }

    static void seen(Long userId, Instant at) {
        SEEN.put(userId, at);
    }

    /** 0 = active now. Null = nothing to show: long ago, switched off by the person, an admin, or the viewer is not logged in. */
    public static Integer minutesAgo(User u) {
        var viewer = SecurityContextHolder.getContext().getAuthentication();
        if (viewer == null || viewer instanceof AnonymousAuthenticationToken) return null;
        if (u.getId() == null || !Boolean.TRUE.equals(u.getShowActive()) || !Boolean.TRUE.equals(u.getEnabled()) || u.getRole() == Role.ADMIN) return null;
        Instant at = SEEN.get(u.getId());
        if (at == null) return null;
        long minutes = Duration.between(at, Instant.now()).toMinutes();
        return minutes < NOW_MINUTES ? Integer.valueOf(0) : minutes > SHOWN_MINUTES ? null : Integer.valueOf((int) minutes);
    }
}
