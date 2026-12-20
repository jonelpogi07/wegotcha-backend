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
    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_BUCKETS = 10_000;
    private final Map<String, long[]> buckets = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        if (path.startsWith("/api/v1/auth/")) {
            long now = System.currentTimeMillis();
            if (buckets.size() > MAX_BUCKETS) {
                buckets.entrySet().removeIf(e -> now - e.getValue()[0] > WINDOW_MS);
            }
            String key = clientKey(req);
            long[] b = buckets.computeIfAbsent(key, k -> new long[]{now, 0});
            synchronized (b) {
                if (now - b[0] > WINDOW_MS) { b[0] = now; b[1] = 0; }
                if (++b[1] > MAX) {
                    res.setStatus(429);
                    res.getWriter().write("Too many requests");
                    return;
                }
            }
        }
        chain.doFilter(req, res);
    }

    // Render terminates TLS in front of the app, so getRemoteAddr() is the proxy for every client.
    private static String clientKey(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) return forwarded.split(",")[0].trim();
        return req.getRemoteAddr();
    }
}
