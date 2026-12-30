package com.wegotcha.backend.service;

import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.domain.MerchantOrder;

import java.time.Duration;
import java.time.LocalDateTime;

/** How long, and how close to the client's pin, a rider must wait before bringing an order back to the store. */
final class DoorWait {
    static final Duration WAIT = Duration.ofMinutes(15);
    /** A phone inside a house can be this far off while the rider stands still. */
    static final double AT_PIN_METERS = 150;
    /** Past this the rider really left; between the two the position is ignored. */
    static final double LEFT_METERS = 300;
    /** Calling the client puts wegotcha in the background, where it sends no position. Longer than this and nobody knows where they were. */
    static final Duration SILENT = Duration.ofMinutes(5);

    private DoorWait() {}

    static double metersFromPin(MerchantOrder o, double lat, double lng) {
        return GeoUtil.haversineKm(o.getDropoffLat(), o.getDropoffLng(), lat, lng) * 1000;
    }

    static boolean silent(MerchantOrder o, LocalDateTime now) {
        return o.getWaitSeenAt() == null || now.isAfter(o.getWaitSeenAt().plus(SILENT));
    }

    static LocalDateTime endsAt(MerchantOrder o) {
        return o.getWaitStartedAt() == null ? null : o.getWaitStartedAt().plus(WAIT);
    }
}
