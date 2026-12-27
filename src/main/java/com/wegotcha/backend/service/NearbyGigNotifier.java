package com.wegotcha.backend.service;

import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.GigVisibility;
import com.wegotcha.backend.domain.GigsterService;
import com.wegotcha.backend.domain.JobCategory;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.JobTiming;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.GigsterServiceRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.NotificationRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class NearbyGigNotifier {
    static final double NEARBY_RADIUS_KM = 3.0;
    // shortcut: caps fan-out at 200 users per gig in query order (not nearest-first); sort by distance or batch if a town outgrows it.
    static final int MAX_NOTIFIED_PER_GIG = 200;
    /** Gigs posted this soon after an unread alert join it, so a busy hour rings once. */
    static final int GROUP_MINUTES = 60;
    private static final List<String> DAYS = List.of("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");

    private final JobPostRepository jobs;
    private final UserRepository users;
    private final NotificationService notifications;
    private final NotificationRepository rows;
    private final GigsterServiceRepository services;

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
        Map.Entry<String, String> area = area(job);
        String body = body(job);
        List<User> nearby = nearbyCandidates(lat, lng, area.getKey(), area.getValue()).stream()
                .filter(u -> poster == null || !Objects.equals(u.getId(), poster.getId())).toList();
        if (nearby.isEmpty()) return;
        Map<Long, Set<JobCategory>> skills = services
                .findByOwnerIdInAndIsActiveTrueOrderBySortOrderAscIdAsc(nearby.stream().map(User::getId).toList()).stream()
                .filter(s -> s.getSkill() != null)
                .collect(Collectors.groupingBy(s -> s.getOwner().getId(), Collectors.mapping(GigsterService::getSkill, Collectors.toSet())));
        String day = workDay(job);
        LocalDateTime since = ManilaTime.now().minusMinutes(GROUP_MINUTES);
        nearby.stream()
                .filter(u -> skillFits(job.getCategory(), skills.get(u.getId())) && dayFits(day, u.getAvailableDays()))
                // People who listed this very skill come first under the cap.
                .sorted(Comparator.comparing(u -> job.getCategory() == null || !skills.getOrDefault(u.getId(), Set.of()).contains(job.getCategory())))
                .limit(MAX_NOTIFIED_PER_GIG)
                .forEach(u -> {
                    if (rows.growNearbyAlert(u.getId(), "Latest: " + body, since) > 0) return;
                    notifications.notify(u, poster, NotificationType.NEARBY_GIG,
                            "New gig near you", body, "/jobs/" + job.getId(), "nearby:" + job.getId());
                });
    }

    /** Nothing listed means we do not know, so the person still hears about it. OTHER fits everything, both ways. */
    private static boolean skillFits(JobCategory gig, Set<JobCategory> skills) {
        return skills == null || gig == null || gig == JobCategory.OTHER || skills.contains(gig) || skills.contains(JobCategory.OTHER);
    }

    private static boolean dayFits(String day, List<String> workingDays) {
        if (day == null || workingDays == null) return true;
        List<String> known = workingDays.stream().filter(DAYS::contains).toList();
        return known.isEmpty() || known.contains(day);
    }

    /** "Mon" to "Sun" as saved on the profile; null when any day will do. */
    private static String workDay(JobPost job) {
        LocalDate date = job.getTiming() == JobTiming.URGENT ? ManilaTime.today()
                : job.getTiming() == JobTiming.SCHEDULED && job.getScheduledAt() != null ? job.getScheduledAt().toLocalDate() : null;
        return date == null ? null : DAYS.get(date.getDayOfWeek().ordinal());
    }

    /** Barangay and city used to reach people without a home pin: the poster's address, when the work is there or has no fixed place. */
    private static Map.Entry<String, String> area(JobPost job) {
        if (job.getBarangay() != null && !job.getBarangay().isBlank()) return Map.entry(job.getBarangay(), Objects.requireNonNullElse(job.getCity(), ""));
        User p = job.getPoster();
        boolean atHome = p != null && (job.getLocationLat() == null
                || Objects.equals(job.getLocationLat(), p.getHomeLat()) && Objects.equals(job.getLocationLng(), p.getHomeLng()));
        return atHome && p.getBarangay() != null && p.getCity() != null ? Map.entry(p.getBarangay(), p.getCity()) : Map.entry("", "");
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
