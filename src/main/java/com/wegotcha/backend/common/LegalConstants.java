package com.wegotcha.backend.common;

/**
 * Legal document version. Bump this together with the text of the Terms, Privacy,
 * Guidelines and Refund pages; every user must accept the new version again.
 * Must match LEGAL_VERSION in wegotcha-web/src/lib/legal.ts.
 */
public final class LegalConstants {
    public static final String CURRENT_LEGAL_VERSION = "2026-12-23";
    /** An installed app shows this until its update loads: it can still sign up, and is asked to accept the new version after. */
    public static final String PREVIOUS_LEGAL_VERSION = "2026-12-12";

    private LegalConstants() {}
}
