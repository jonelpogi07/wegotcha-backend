package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.GigsterServiceRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.NotificationRepository;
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
    @Mock NotificationRepository rows;
    @Mock GigsterServiceRepository services;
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
    void gigWithOnlyAPinReachesThePostersBarangayWhenItIsAtTheirHome() {
        User home = User.builder().id(1L).homeLat(LAT).homeLng(LNG).barangay("San Roque").city("Manila").build();
        JobPost job = gig(15L);
        job.setPoster(home);
        job.setBarangay("");
        job.setCity("");
        User local = User.builder().id(6L).build();
        when(users.findByBarangayAndCityAndHomeLatIsNull("San Roque", "Manila")).thenReturn(List.of(local));

        post(job);

        verify(notifications).notify(eq(local), any(), any(), any(), eq("Fix sink · ₱500"), any(), any());
    }

    @Test
    void gigPinnedAwayFromHomeDoesNotUseThePostersBarangay() {
        JobPost job = gig(16L);
        job.setPoster(User.builder().id(1L).homeLat(LAT + 1).homeLng(LNG).barangay("San Roque").city("Manila").build());
        job.setBarangay("");
        job.setCity("");

        post(job);

        verify(users, never()).findByBarangayAndCityAndHomeLatIsNull(any(), any());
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

    private void near(User... people) {
        when(users.findInBox(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of(people));
    }

    private void listed(GigsterService... items) {
        when(services.findByOwnerIdInAndIsActiveTrueOrderBySortOrderAscIdAsc(any())).thenReturn(List.of(items));
    }

    private static GigsterService can(User who, JobCategory skill) {
        return GigsterService.builder().owner(who).skill(skill).build();
    }

    private void told(User u) {
        verify(notifications).notify(eq(u), any(), any(), any(), any(), any(), any());
    }

    private void notTold(User u) {
        verify(notifications, never()).notify(eq(u), any(), any(), any(), any(), any(), any());
    }

    @Test
    void peopleWhoListedSkillsHearOnlyAboutGigsThatFit() {
        User cleaner = pinned(20L, LAT, LNG), tutor = pinned(21L, LAT, LNG), anything = pinned(22L, LAT, LNG), unknown = pinned(23L, LAT, LNG);
        near(cleaner, tutor, anything, unknown);
        listed(can(cleaner, JobCategory.CLEANING), can(tutor, JobCategory.TUTORING_LESSONS), can(anything, JobCategory.OTHER));
        JobPost job = gig(20L);
        job.setCategory(JobCategory.CLEANING);
        post(job);
        told(cleaner);
        told(anything);
        told(unknown);
        notTold(tutor);
    }

    @Test
    void anOtherGigFitsEveryone() {
        User tutor = pinned(21L, LAT, LNG);
        near(tutor);
        listed(can(tutor, JobCategory.TUTORING_LESSONS));
        JobPost job = gig(21L);
        job.setCategory(JobCategory.OTHER);
        post(job);
        told(tutor);
    }

    @Test
    void aDatedGigSkipsPeopleWhoDoNotWorkThatDay() {
        User weekday = pinned(24L, LAT, LNG), weekend = pinned(25L, LAT, LNG), old = pinned(26L, LAT, LNG);
        weekday.setAvailableDays(List.of("Mon", "Tue"));
        weekend.setAvailableDays(List.of("Sat", "Sun"));
        old.setAvailableDays(List.of("Lunes"));
        near(weekday, weekend, old);
        JobPost job = gig(22L);
        job.setTiming(JobTiming.SCHEDULED);
        job.setScheduledAt(java.time.LocalDateTime.of(2027, 1, 3, 9, 0)); // a Sunday
        post(job);
        told(weekend);
        told(old);
        notTold(weekday);
    }

    @Test
    void aFlexibleGigReachesPeopleOnAnyWorkingDay() {
        User u = pinned(27L, LAT, LNG);
        u.setAvailableDays(List.of("Mon"));
        near(u);
        JobPost job = gig(23L);
        job.setTiming(JobTiming.FLEXIBLE);
        post(job);
        told(u);
    }

    @Test
    void peopleWhoseSkillFitsComeFirstUnderTheCap() {
        List<User> crowd = new ArrayList<>();
        for (long i = 100; i < 100 + NearbyGigNotifier.MAX_NOTIFIED_PER_GIG; i++) crowd.add(pinned(i, LAT, LNG));
        User cleaner = pinned(999L, LAT, LNG);
        crowd.add(cleaner);
        near(crowd.toArray(User[]::new));
        listed(can(cleaner, JobCategory.CLEANING));
        JobPost job = gig(24L);
        job.setCategory(JobCategory.CLEANING);
        post(job);
        told(cleaner);
    }

    @Test
    void aRecentUnreadAlertGrowsInsteadOfASecondOne() {
        User u = pinned(28L, LAT, LNG);
        near(u);
        when(rows.growNearbyAlert(eq(28L), any(), any())).thenReturn(1);
        post(gig(25L));
        verifyNoInteractions(notifications);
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
