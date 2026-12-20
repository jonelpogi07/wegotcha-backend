package com.wegotcha.backend.service;

import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.domain.GigVisibility;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class NearbyGigNotifier {
    static final double NEARBY_RADIUS_KM = 3.0;
    // shortcut: caps fan-out at 200 users per gig in query order (not nearest-first); sort by distance or batch if a town outgrows it.
    static final int MAX_NOTIFIED_PER_GIG = 200;

    private final JobPostRepository jobs;
    private final UserRepository users;
    private final NotificationService notifications;

    // After commit on another thread, so it needs its own transaction to write rows; Spring only allows
    // REQUIRES_NEW (or NOT_SUPPORTED) on a @TransactionalEventListener, so it sits on the handler itself.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onGigPosted(GigPostedEvent e) {
        JobPost job = jobs.findById(e.jobId()).orElse(null);
        // DIRECT gigs target one person.
        // Re-checked here: the gig may have been closed or filled before this async listener ran.
        if (job == null || job.getStatus() != JobStatus.OPEN) return;
        if (job.getVisibility() != GigVisibility.PUBLIC) return;
        Double lat = job.getLocationLat();
        Double lng = job.getLocationLng();
        User poster = job.getPoster();
        String title = "New gig near you";
        String body = body(job);
        nearbyCandidates(lat, lng, job.getBarangay(), job.getCity()).stream()
                .filter(u -> poster == null || !Objects.equals(u.getId(), poster.getId()))
                .limit(MAX_NOTIFIED_PER_GIG)
                .forEach(u -> notifications.notify(u, poster,
                        NotificationType.NEARBY_GIG,
                        title, body, "/jobs/" + job.getId(), "nearby:" + job.getId()));
    }

    /** Users with a home pin within the radius, plus users without one in the same barangay and city. */
    List<User> nearbyCandidates(Double lat, Double lng, String barangay, String city) {
        List<User> out = new ArrayList<>();
        if (lat != null && lng != null) {
            double dLat = NEARBY_RADIUS_KM / 111.0;
            double dLng = NEARBY_RADIUS_KM / (111.0 * Math.cos(Math.toRadians(lat)));
            for (User u : users.findInBox(lat - dLat, lat + dLat, lng - dLng, lng + dLng)) {
                if (u.getHomeLat() != null && u.getHomeLng() != null
                        && GeoUtil.haversineKm(lat, lng, u.getHomeLat(), u.getHomeLng()) <= NEARBY_RADIUS_KM) {
                    out.add(u);
                }
            }
        }
        if (barangay != null && !barangay.isBlank() && city != null && !city.isBlank()) {
            out.addAll(users.findByBarangayAndCityAndHomeLatIsNull(barangay, city));
        }
        return out;
    }

    private static String body(JobPost job) {
        StringBuilder b = new StringBuilder(job.getTitle() == null ? "" : job.getTitle());
        if (job.getBarangay() != null && !job.getBarangay().isBlank()) b.append(" · ").append(job.getBarangay().trim());
        if (job.getAmount() != null) {
            b.append(" · ₱").append(BigDecimal.valueOf(job.getAmount()).stripTrailingZeros().toPlainString());
        }
        return b.toString();
    }
}
