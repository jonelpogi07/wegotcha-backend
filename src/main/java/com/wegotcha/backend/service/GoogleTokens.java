package com.wegotcha.backend.service;

import org.jose4j.jwa.AlgorithmConstraints;
import org.jose4j.jwk.HttpsJwks;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.MalformedClaimException;
import org.jose4j.jwt.consumer.InvalidJwtException;
import org.jose4j.jwt.consumer.JwtConsumer;
import org.jose4j.jwt.consumer.JwtConsumerBuilder;
import org.jose4j.keys.resolvers.HttpsJwksVerificationKeyResolver;
import org.jose4j.keys.resolvers.VerificationKeyResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

/** Proves that a login token really came from Google and was made for wegotcha. */
@Service
public class GoogleTokens {
    private static final long FRESH_SECONDS = 5 * 60;

    /** emailTrusted: Google can vouch that this person owns the address today, not only when they joined Google. */
    public record Account(String sub, String email, String firstName, String lastName, boolean emailTrusted) {}

    private final JwtConsumer consumer;

    @Autowired
    public GoogleTokens(@Value("${app.google.client-id}") String clientId, @Value("${app.google.keys-url}") String keysUrl) {
        this(clientId, new HttpsJwksVerificationKeyResolver(new HttpsJwks(keysUrl)));
    }

    GoogleTokens(String clientId, VerificationKeyResolver keys) {
        consumer = clientId.isBlank() ? null : new JwtConsumerBuilder()
            .setVerificationKeyResolver(keys)
            .setJwsAlgorithmConstraints(AlgorithmConstraints.ConstraintType.PERMIT, AlgorithmIdentifiers.RSA_USING_SHA256)
            .setExpectedIssuers(true, "https://accounts.google.com", "accounts.google.com")
            .setExpectedAudience(clientId.trim())
            .setRequireExpirationTime()
            .setRequireSubject()
            .setAllowedClockSkewInSeconds(60)
            .build();
    }

    public Account verify(String idToken) { return account(claims(idToken)); }

    /** For something that cannot be undone: a token kept from an earlier login is not enough. */
    public Account verifyFresh(String idToken) {
        JwtClaims c = claims(idToken);
        try {
            if (c.getIssuedAt() == null || c.getIssuedAt().getValue() < System.currentTimeMillis() / 1000 - FRESH_SECONDS) throw refused();
        } catch (MalformedClaimException e) {
            throw refused();
        }
        return account(c);
    }

    private JwtClaims claims(String idToken) {
        if (consumer == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Google login is not available right now. Use your email instead.");
        if (idToken == null || idToken.isBlank()) throw refused();
        try {
            return consumer.processToClaims(idToken);
        } catch (InvalidJwtException e) {
            throw refused();
        }
    }

    private static Account account(JwtClaims c) {
        String email = text(c, "email");
        if (email.isEmpty() || !Boolean.parseBoolean(String.valueOf(c.getClaimValue("email_verified")))) throw refused();
        boolean trusted = email.toLowerCase(Locale.ROOT).endsWith("@gmail.com") || !text(c, "hd").isEmpty();
        return new Account(text(c, "sub"), email, text(c, "given_name"), text(c, "family_name"), trusted);
    }

    private static String text(JwtClaims c, String name) {
        return c.getClaimValue(name) instanceof String s ? s.trim() : "";
    }

    private static ResponseStatusException refused() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google could not confirm this login. Please try again.");
    }
}
