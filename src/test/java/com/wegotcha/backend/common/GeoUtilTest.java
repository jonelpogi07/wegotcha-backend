package com.wegotcha.backend.common;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GeoUtilTest {
    @Test
    void knownDistanceAbout7Km() {
        double km = GeoUtil.haversineKm(15.2740, 120.5660, 15.3367, 120.5897);
        assertEquals(7.42, km, 0.1);
    }

    @Test
    void samePointIsZero() {
        assertEquals(0.0, GeoUtil.haversineKm(15.27, 120.56, 15.27, 120.56), 1e-9);
    }

    @Test
    void approxKmIsWholeAndHidesWhereInTheSquareThePinIs() {
        // Two houses about 700 m apart in one square: no viewer position may tell them apart.
        for (double lat = 15.20; lat < 15.35; lat += 0.0007) {
            Double a = GeoUtil.approxKm(lat, 120.60, 15.2701, 120.5601);
            assertEquals(a, GeoUtil.approxKm(lat, 120.60, 15.2749, 120.5649));
            assertEquals(Math.rint(a), a);
        }
        assertEquals(3.0, GeoUtil.approxKm(15.302, 120.565, 15.275, 120.565));
        assertEquals(null, GeoUtil.approxKm(null, null, 15.27, 120.56));
    }

    @Test
    void halfPinRejected() {
        assertThrows(ResponseStatusException.class, () -> GeoUtil.requireValidPin(15.0, null, false));
    }

    @Test
    void outOfRangeRejected() {
        assertThrows(ResponseStatusException.class, () -> GeoUtil.requireValidPin(91.0, 120.0, false));
    }

    @Test
    void pinOutsideThePhilippinesRejected() {
        assertThrows(ResponseStatusException.class, () -> GeoUtil.requireValidPin(0.0, 0.0, true));
        assertThrows(ResponseStatusException.class, () -> GeoUtil.requireValidPin(40.7, -74.0, false));
    }

    @Test
    void bambanPinAccepted() {
        GeoUtil.requireValidPin(15.2937, 120.5614, true);
    }

    @Test
    void missingRequiredRejected() {
        assertThrows(ResponseStatusException.class, () -> GeoUtil.requireValidPin(null, null, true));
    }
}
