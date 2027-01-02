package com.wegotcha.backend.service;

import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import org.springframework.context.ApplicationEventPublisher;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** What an admin approved about a store, service or property. A later change of it is told to the admins; the edit itself is allowed. */
public record ListingPlace(String name, String barangay, String city, Double lat, Double lng) {
    private static final double MOVED_KM = 0.1;

    public void tellAdminsOfChange(ListingPlace now, ApplicationEventPublisher publisher, Long ownerId, String kind, String tab, Long id) {
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(name, now.name)) changed.add("the name to \"" + now.name + "\"");
        if (!Objects.equals(barangay, now.barangay) || !Objects.equals(city, now.city)) changed.add("the address to " + now.barangay + ", " + now.city);
        if (moved(now)) changed.add("the map pin");
        if (changed.isEmpty()) return;
        publisher.publishEvent(new AdminAlerts.Alert(ownerId, "Approved " + kind + " changed",
            "changed " + String.join(" and ", changed) + " of the approved " + kind + " \"" + name + "\".",
            "/admin?tab=" + tab, "listing-changed:" + tab + ":" + id + ":" + ManilaTime.now()));
    }

    private boolean moved(ListingPlace now) {
        if (lat == null || lng == null || now.lat == null || now.lng == null) return lat == null && now.lat != null;
        return GeoUtil.haversineKm(lat, lng, now.lat, now.lng) > MOVED_KM;
    }
}
