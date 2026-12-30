package com.wegotcha.backend.security;

import com.wegotcha.backend.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {
    private final JwtService jwtService;
    private final AppUserDetailsService userDetailsService;
    private final UserRepository userRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            try {
                Long userId = jwtService.parseSubject(token);
                var user = userRepository.findById(userId).orElse(null);
                if (user != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                    // Spring's pre-built UserDetails ignores `enabled`, so suspension must be enforced here.
                    if (!Boolean.TRUE.equals(user.getEnabled())) throw new IllegalStateException("user disabled");
                    int currentVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
                    if (jwtService.parseTokenVersion(token) != currentVersion) throw new IllegalStateException("stale token");
                    UserDetails ud = userDetailsService.loadUserByUsername(user.getEmail());
                    UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(ud, null, ud.getAuthorities());
                    auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(req));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                    com.wegotcha.backend.common.Presence.seen(userId);
                    if (com.wegotcha.backend.common.Presence.needsSaving(user)) userRepository.saveLastSeen(userId, com.wegotcha.backend.common.ManilaTime.now());
                }
            } catch (Exception ex) {
            log.debug("JWT auth failed: {}", ex.getMessage());
        }
        }
        chain.doFilter(req, res);
    }
}