package com.wegotcha.backend.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Legal document version. Bump this together with the text of the Terms, Privacy,
 * Guidelines and Refund pages; every user must accept the new version again.
 * Must match LEGAL_VERSION in wegotcha-web/src/lib/legal.ts.
 */
public final class LegalConstants {
    public static final String CURRENT_LEGAL_VERSION = "2027-01-02";
    /** An installed app shows this until its update loads: it can still sign up, and is asked to accept the new version after. */
    public static final String PREVIOUS_LEGAL_VERSION = "2026-12-31.2";

    public static void requireAccepted(String version) {
        if (!CURRENT_LEGAL_VERSION.equals(version) && !PREVIOUS_LEGAL_VERSION.equals(version)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You must accept the current Terms and Privacy Policy");
        }
    }

    private LegalConstants() {}
}
