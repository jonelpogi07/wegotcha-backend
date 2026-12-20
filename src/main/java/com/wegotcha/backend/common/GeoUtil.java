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

    /** Straight-line km rounded to 0.1, or null when any coordinate is missing. */
    public static Double roundedKm(Double lat1, Double lng1, Double lat2, Double lng2) {
        if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) return null;
        return Math.round(haversineKm(lat1, lng1, lat2, lng2) * 10) / 10.0;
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
