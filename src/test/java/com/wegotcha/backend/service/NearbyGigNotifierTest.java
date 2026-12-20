package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NearbyGigNotifierTest {
    @Mock JobPostRepository jobs;
    @Mock UserRepository users;
    @Mock NotificationService notifications;
    @InjectMocks NearbyGigNotifier notifier;

    static final double LAT = 14.60, LNG = 121.00;
    final User poster = User.builder().id(1L).homeLat(LAT).homeLng(LNG).build();

    private static User pinned(long id, double lat, double lng) {
        return User.builder().id(id).homeLat(lat).homeLng(lng).barangay("Other").city("Manila").build();
    }

    private JobPost gig(long id) {
        return JobPost.builder().id(id).title("Fix sink").barangay("San Roque").city("Manila").amount(500.0)
                .locationLat(LAT).locationLng(LNG).poster(poster).visibility(GigVisibility.PUBLIC).build();
    }

    private void post(JobPost job) {
        when(jobs.findById(job.getId())).thenReturn(Optional.of(job));
        notifier.onGigPosted(new GigPostedEvent(job.getId()));
    }

    @Test
    void userWithin3kmIsNotifiedAndUserAt5kmIsNot() {
        User near = pinned(2L, LAT + 0.018, LNG); // ~2 km
        User far = pinned(3L, LAT + 0.045, LNG);  // ~5 km
        when(users.findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of(near, far));

        post(gig(10L));

        verify(notifications).notify(eq(near), eq(poster), eq(NotificationType.NEARBY_GIG), eq("New gig near you"),
                eq("Fix sink · San Roque · ₱500"), eq("/jobs/10"), eq("nearby:10"));
        verify(notifications, never()).notify(eq(far), any(), any(), any(), any(), any(), any());
    }

    @Test
    void boxIsThreeKmAroundThePin() {
        notifier.nearbyCandidates(LAT, LNG, null, null);
        double dLng = 3.0 / (111.0 * Math.cos(Math.toRadians(LAT)));
        verify(users).findInBox(AdditionalMatchers.eq(LAT - 3.0 / 111.0, 1e-9), AdditionalMatchers.eq(LAT + 3.0 / 111.0, 1e-9),
                AdditionalMatchers.eq(LNG - dLng, 1e-9), AdditionalMatchers.eq(LNG + dLng, 1e-9));
    }

    @Test
    void directGigNotifiesNobody() {
        JobPost job = gig(11L);
        job.setVisibility(GigVisibility.DIRECT);
        post(job);
        verifyNoInteractions(users, notifications);
    }

    @Test
    void gigNoLongerOpenNotifiesNobody() {
        JobPost job = gig(13L);
        job.setStatus(JobStatus.CANCELLED);
        post(job);
        verifyNoInteractions(users, notifications);
    }

    @Test
    void gigWithoutPinFallsBackToBarangayAndCity() {
        JobPost job = gig(13L);
        job.setLocationLat(null);
        job.setLocationLng(null);
        User local = User.builder().id(4L).barangay("San Roque").city("Manila").build();
        when(users.findByBarangayAndCityAndHomeLatIsNull("San Roque", "Manila")).thenReturn(List.of(local));

        post(job);

        verify(users, never()).findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble());
        verify(notifications).notify(eq(local), eq(poster), eq(NotificationType.NEARBY_GIG), any(), any(), any(), eq("nearby:13"));
    }

    @Test
    void userWithoutHomePinInSameBarangayIsNotified() {
        User local = User.builder().id(5L).barangay("San Roque").city("Manila").build();
        when(users.findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of());
        when(users.findByBarangayAndCityAndHomeLatIsNull("San Roque", "Manila")).thenReturn(List.of(local));

        post(gig(14L));

        verify(notifications).notify(eq(local), any(), any(), any(), any(), any(), any());
    }

    @Test
    void posterIsNeverNotified() {
        when(users.findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of(poster));
        post(gig(15L));
        verifyNoInteractions(notifications);
    }

    @Test
    void pinnedUserInDifferentBarangayWithin3kmIsNotified() {
        User neighbour = pinned(8L, LAT + 0.009, LNG); // barangay "Other"
        when(users.findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of(neighbour));
        post(gig(17L));
        verify(notifications).notify(eq(neighbour), any(), any(), any(), any(), any(), any());
    }

    @Test
    void nullLocationNeverThrows() {
        assertTrue(assertDoesNotThrow(() -> notifier.nearbyCandidates(null, null, null, null)).isEmpty());
        assertDoesNotThrow(() -> notifier.nearbyCandidates(LAT, null, " ", "Manila"));
        verifyNoInteractions(users);
        when(users.findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(User.builder().id(9L).build())); // no home pin in the box result
        assertTrue(notifier.nearbyCandidates(LAT, LNG, null, null).isEmpty());
    }

    @Test
    void perGigCapIsRespected() {
        List<User> crowd = new ArrayList<>();
        for (long i = 100; i < 100 + NearbyGigNotifier.MAX_NOTIFIED_PER_GIG + 50; i++) crowd.add(pinned(i, LAT, LNG));
        when(users.findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenReturn(crowd);

        post(gig(18L));

        verify(notifications, times(NearbyGigNotifier.MAX_NOTIFIED_PER_GIG))
                .notify(any(), any(), any(), any(), any(), any(), any());
    }
}
