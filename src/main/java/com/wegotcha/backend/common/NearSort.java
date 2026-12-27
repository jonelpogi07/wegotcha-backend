package com.wegotcha.backend.common;

import com.wegotcha.backend.domain.User;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.JpaSort;

/** Puts lists in order of distance from the viewer's home pin. Places without a pin go last (PostgreSQL sorts nulls last). */
public final class NearSort {
    /** What "near you" means in the lists. The website and the app use the same number (LOCAL_KM). */
    public static final double LOCAL_KM = 15;
    private static final double KM_PER_DEGREE = 111.195;

    private NearSort() {}

    /** Distance first, then the given order; only the given order for someone without a home pin. */
    public static Sort byHome(User viewer, String latPath, String lngPath, Sort then) {
        if (!hasHome(viewer)) return then;
        // Only numbers from our own database go into the text, never what someone typed.
        String dLat = "(" + latPath + " - " + viewer.getHomeLat() + ")", dLng = "(" + lngPath + " - " + viewer.getHomeLng() + ")";
        return JpaSort.unsafe(dLat + " * " + dLat + " + " + dLng + " * " + dLng + " * " + lngScale(viewer.getHomeLat())).and(then);
    }

    /** A private pin is sorted by the middle of its grid square, like the distance shown (see GeoUtil.approxKm). */
    public static String privatePin(String path) {
        return "((floor(" + path + " * 200) + 0.5) / 200)";
    }

    public static boolean hasHome(User viewer) {
        return viewer != null && viewer.getHomeLat() != null && viewer.getHomeLng() != null;
    }

    /** A degree of longitude is shorter than one of latitude; squared, to go with squared distances. */
    public static double lngScale(double lat) {
        double c = Math.cos(Math.toRadians(lat));
        return c * c;
    }

    /** Kilometres as squared degrees of latitude, the unit the queries compare in. */
    public static double squaredDegrees(double km) {
        double d = km / KM_PER_DEGREE;
        return d * d;
    }
}
