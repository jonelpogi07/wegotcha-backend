package com.wegotcha.backend.domain;

/**
 * Canonical category/skill set for gigs, gigsters and gigster services.
 * The first five values are the legacy job categories, so existing rows stay valid.
 */
public enum JobCategory {
    ERRANDS_DELIVERY,
    HOME_REPAIR,
    CLEANING,
    EVENTS,
    DIGITAL_ADMIN,
    BEAUTY_GROOMING,
    APPLIANCE_AIRCON,
    MOVING_HAULING,
    CAREGIVING_PET,
    TUTORING_LESSONS,
    PHOTOGRAPHY_MEDIA,
    OTHER
}
