package com.wegotcha.backend.common;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Blocks password guessing on one account: too many wrong passwords lock that email for a while. */
@Component
public class LoginThrottle {
    static final int MAX_FAILURES = 10;
    static final long WINDOW_MS = 15 * 60_000L;
    private static final int MAX_ENTRIES = 10_000;
    // shortcut: in memory, one server only and reset on restart; move to the database if we scale out.
    private final Map<String, long[]> failures = new ConcurrentHashMap<>();

    public void checkAllowed(String email) {
        long[] f = failures.get(key(email));
        if (f != null && System.currentTimeMillis() - f[0] <= WINDOW_MS && f[1] >= MAX_FAILURES) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Too many wrong passwords. Try again in 15 minutes.");
        }
    }

    public void recordFailure(String email) {
        long now = System.currentTimeMillis();
        if (failures.size() > MAX_ENTRIES) failures.entrySet().removeIf(e -> now - e.getValue()[0] > WINDOW_MS);
        long[] f = failures.computeIfAbsent(key(email), k -> new long[]{now, 0});
        synchronized (f) {
            if (now - f[0] > WINDOW_MS) { f[0] = now; f[1] = 0; }
            f[1]++;
        }
    }

    public void clear(String email) {
        failures.remove(key(email));
    }

    private static String key(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }
}
