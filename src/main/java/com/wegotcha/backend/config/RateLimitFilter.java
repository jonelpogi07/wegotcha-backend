package com.wegotcha.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
@Order(1)
public class RateLimitFilter extends OncePerRequestFilter {
    private static final int MAX = 20;
    private static final int PEOPLE_MAX = 200;
    private static final long WINDOW_MS = 60_000L;
    // Each email code costs one of a small daily number of free emails.
    private static final int EMAIL_CODE_MAX = 10;
    private static final long EMAIL_CODE_WINDOW_MS = 3_600_000L;
    private static final int MAX_BUCKETS = 10_000;
    private final Map<String, long[]> buckets = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        // Saving a number answers "already registered", so it must not be a way to test many numbers.
        boolean savePhone = "PUT".equals(req.getMethod()) && path.startsWith("/api/v1/phone-check");
        // The same for guessing promo codes.
        boolean enterCode = "POST".equals(req.getMethod()) && path.startsWith("/api/v1/invites/code");
        // Its own bucket, so a phone that keeps crashing can still log in.
        boolean crash = "POST".equals(req.getMethod()) && path.startsWith("/api/v1/crash-reports");
        // Many phones on one mobile network can share an address, so this only stops a script.
        boolean people = path.startsWith("/api/v1/jobs/search-nearby-gigsters");
        if (path.startsWith("/api/v1/auth/") || savePhone || enterCode || crash || people) {
            boolean emailCode = path.startsWith("/api/v1/auth/email-code") || path.startsWith("/api/v1/auth/forgot-password");
            int max = emailCode ? EMAIL_CODE_MAX : people ? PEOPLE_MAX : MAX;
            long window = emailCode ? EMAIL_CODE_WINDOW_MS : WINDOW_MS;
            long now = System.currentTimeMillis();
            if (buckets.size() > MAX_BUCKETS) {
                buckets.entrySet().removeIf(e -> now - e.getValue()[0] > e.getValue()[2]);
            }
            String key = (emailCode ? "email-code|" : crash ? "crash|" : people ? "people|" : enterCode ? "code|" : "") + clientKey(req);
            long[] b = buckets.computeIfAbsent(key, k -> new long[]{now, 0, window});
            synchronized (b) {
                if (now - b[0] > window) { b[0] = now; b[1] = 0; }
                if (++b[1] > max) {
                    res.setStatus(429);
                    res.getWriter().write("Too many requests");
                    return;
                }
            }
        }
        chain.doFilter(req, res);
    }

    // Render sits behind Cloudflare, which sets CF-Connecting-IP itself. The first X-Forwarded-For entry is
    // whatever the client sent, so only the last one (added by the nearest proxy) is usable as a fallback.
    private static String clientKey(HttpServletRequest req) {
        String cloudflare = req.getHeader("CF-Connecting-IP");
        if (cloudflare != null && !cloudflare.isBlank()) return cloudflare.trim();
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) return forwarded.substring(forwarded.lastIndexOf(',') + 1).trim();
        return req.getRemoteAddr();
    }
}
