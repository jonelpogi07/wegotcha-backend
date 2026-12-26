package com.wegotcha.backend.service;

import org.jose4j.jwk.RsaJsonWebKey;
import org.jose4j.jwk.RsaJwkGenerator;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.NumericDate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class GoogleTokensTest {
    private static RsaJsonWebKey google;
    private static RsaJsonWebKey stranger;
    private final GoogleTokens tokens = new GoogleTokens("web-client", (jws, ctx) -> google.getPublicKey());

    @BeforeAll
    static void keys() throws Exception {
        google = RsaJwkGenerator.generateJwk(2048);
        stranger = RsaJwkGenerator.generateJwk(2048);
    }

    private static JwtClaims claims() {
        JwtClaims c = new JwtClaims();
        c.setIssuer("https://accounts.google.com");
        c.setAudience("web-client");
        c.setSubject("g-1");
        c.setIssuedAtToNow();
        c.setExpirationTimeMinutesInTheFuture(60);
        c.setStringClaim("email", "Ana@gmail.com");
        c.setClaim("email_verified", true);
        c.setStringClaim("given_name", "Ana");
        return c;
    }

    private static String sign(RsaJsonWebKey key, JwtClaims c, String alg) throws Exception {
        JsonWebSignature s = new JsonWebSignature();
        s.setPayload(c.toJson());
        s.setAlgorithmHeaderValue(alg);
        s.setKey(key.getPrivateKey());
        return s.getCompactSerialization();
    }

    private static String token(Consumer<JwtClaims> change) throws Exception {
        JwtClaims c = claims();
        change.accept(c);
        return sign(google, c, "RS256");
    }

    private void refused(String token) {
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> tokens.verify(token)).getStatusCode().value());
    }

    @Test
    void aRealGoogleTokenGivesTheAccount() throws Exception {
        GoogleTokens.Account a = tokens.verify(token(c -> {}));
        assertEquals("g-1", a.sub());
        assertEquals("Ana@gmail.com", a.email());
        assertEquals("Ana", a.firstName());
        assertEquals("", a.lastName()); // Google does not always send a family name
        assertTrue(a.emailTrusted());
    }

    @Test
    void fakeWrongOrOldTokensAreRefused() throws Exception {
        refused(null);
        refused("nonsense");
        refused(sign(stranger, claims(), "RS256"));
        refused(sign(google, claims(), "RS512"));
        refused(token(c -> c.setAudience("another-app")));
        refused(token(c -> c.setIssuer("https://evil.example")));
        refused(token(c -> c.setExpirationTime(NumericDate.fromSeconds(NumericDate.now().getValue() - 600))));
        refused(token(c -> c.setClaim("email_verified", false)));
        refused(token(c -> c.unsetClaim("email")));
        refused(token(c -> c.unsetClaim("sub")));
    }

    @Test
    void onlyGmailOrAGoogleWorkspaceAddressProvesWhoOwnsTheEmailToday() throws Exception {
        assertFalse(tokens.verify(token(c -> c.setStringClaim("email", "ana@company.ph"))).emailTrusted());
        assertFalse(tokens.verify(token(c -> c.setStringClaim("email", "ana@notgmail.com"))).emailTrusted());
        assertTrue(tokens.verify(token(c -> { c.setStringClaim("email", "ana@company.ph"); c.setStringClaim("hd", "company.ph"); })).emailTrusted());
    }

    @Test
    void deletingNeedsAFreshLoginNotAnOldToken() throws Exception {
        assertEquals("g-1", tokens.verifyFresh(token(c -> {})).sub());
        String old = token(c -> c.setIssuedAt(NumericDate.fromSeconds(NumericDate.now().getValue() - 600)));
        assertEquals("g-1", tokens.verify(old).sub());
        assertThrows(ResponseStatusException.class, () -> tokens.verifyFresh(old));
        assertThrows(ResponseStatusException.class, () -> tokens.verifyFresh(token(c -> c.unsetClaim("iat"))));
    }

    @Test
    void withoutAClientIdNothingIsAccepted() throws Exception {
        GoogleTokens off = new GoogleTokens("", (jws, ctx) -> google.getPublicKey());
        String t = token(c -> c.setAudience(""));
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> off.verify(t)).getStatusCode().value());
    }
}
