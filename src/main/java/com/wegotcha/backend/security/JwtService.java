package com.wegotcha.backend.security;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Service
public class JwtService {
    static final long ADMIN_EXPIRY_MS = 86_400_000L;
    @Value("${jwt.secret}") private String secret;
    @Value("${jwt.expiry-ms}") private long expiryMs;

    private SecretKey key() {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("jwt.secret must be at least 32 bytes");
        }
        return Keys.hmacShaKeyFor(bytes);
    }

    public String issue(User u) {
        return Jwts.builder()
            .subject(String.valueOf(u.getId()))
            .claim("email", u.getEmail())
            .claim("ver", u.getTokenVersion() == null ? 0 : u.getTokenVersion())
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + getExpiryMs(u)))
            .signWith(key())
            .compact();
    }

    public Long parseSubject(String token) {
        String sub = Jwts.parser().verifyWith(key()).build().parseSignedClaims(token).getPayload().getSubject();
        return Long.valueOf(sub);
    }

    public long parseTokenVersion(String token) {
        Integer version = Jwts.parser().verifyWith(key()).build().parseSignedClaims(token)
            .getPayload().get("ver", Integer.class);
        return version == null ? 0 : version;
    }

    /** Admins log in every day; a lost admin phone must not stay open for a month. */
    public long getExpiryMs(User u) { return u.getRole() == Role.ADMIN ? Math.min(expiryMs, ADMIN_EXPIRY_MS) : expiryMs; }
}