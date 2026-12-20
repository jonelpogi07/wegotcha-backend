package com.wegotcha.backend.domain;

public enum ReportType {
    GIG_REPORT,
    CHAT_REPORT,
    /** A report against another user's profile. No gig, no appeal window. */
    USER_REPORT,
    /** A report against a gig, store, service or property listing. No appeal window. */
    LISTING_REPORT
}
