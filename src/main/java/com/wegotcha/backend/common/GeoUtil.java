package com.wegotcha.backend.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class GeoUtil {
    private static final double EARTH_RADIUS_KM = 6371.0;

    private GeoUtil() {
    }

    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
    }

    /** False only when both places are known and farther apart than km: an unknown place is never ruled out. */
    public static boolean maybeWithin(double km, Double lat1, Double lng1, Double lat2, Double lng2) {
        return lat1 == null || lng1 == null || lat2 == null || lng2 == null || haversineKm(lat1, lng1, lat2, lng2) <= km;
    }

    /**
     * Whole km from the viewer to someone's private pin, or null when either is missing. The private pin is moved to
     * the middle of its grid square (about 500 m) first: rounding alone would let a viewer move their own pin and
     * narrow down the exact house.
     */
    public static Double approxKm(Double viewerLat, Double viewerLng, Double privateLat, Double privateLng) {
        if (viewerLat == null || viewerLng == null || privateLat == null || privateLng == null) return null;
        return (double) Math.round(haversineKm(viewerLat, viewerLng, gridMiddle(privateLat), gridMiddle(privateLng)));
    }

    /** About 250 m off at most: enough for a distance, not enough to find the door. */
    public static Double blur(Double degrees) {
        return degrees == null ? null : gridMiddle(degrees);
    }

    private static double gridMiddle(double degrees) {
        return (Math.floor(degrees * 200) + 0.5) / 200;
    }

    public static void requireValidPin(Double lat, Double lng, boolean required) {
        if (lat == null && lng == null) {
            if (required) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Location pin is required");
            }
            return;
        }
        if (lat == null || lng == null
                || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid location pin");
        }
        // A pin at 0,0 (or anywhere outside the country) is a missing pin in disguise.
        if (lat < 4 || lat > 22 || lng < 116 || lng > 127) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pin must be inside the Philippines");
        }
    }
}
