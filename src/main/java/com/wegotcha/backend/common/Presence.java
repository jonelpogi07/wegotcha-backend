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
 * The exact time is in memory; users.last_seen_at keeps a rougher one (10 minutes) that survives a restart.
 * shortcut: works for one server only; read the column alone with a second server.
 */
public final class Presence {
    private static final int NOW_MINUTES = 2, SAVE_MINUTES = 10, SHOWN_MINUTES = 30 * 24 * 60;
    private static final Map<Long, Instant> SEEN = new ConcurrentHashMap<>();

    private Presence() {}

    public static void seen(Long userId) {
        seen(userId, Instant.now());
    }

    /** The saved time is old enough to write again. */
    public static boolean needsSaving(User u) {
        return u.getLastSeenAt() == null || u.getLastSeenAt().isBefore(ManilaTime.now().minusMinutes(SAVE_MINUTES));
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
        if (at == null && u.getLastSeenAt() == null) return null;
        long minutes = at != null ? Duration.between(at, Instant.now()).toMinutes() : Duration.between(u.getLastSeenAt(), ManilaTime.now()).toMinutes();
        return minutes < NOW_MINUTES ? Integer.valueOf(0) : minutes > SHOWN_MINUTES ? null : Integer.valueOf((int) minutes);
    }
}
