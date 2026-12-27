package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateReviewRequest;
import com.wegotcha.backend.dto.ReviewDTO;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewControllerTest {
    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository apps = mock(ApplicationRepository.class);
    private final ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final StayBookingRepository stays = mock(StayBookingRepository.class);
    private final PropertyRepository properties = mock(PropertyRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ReviewController controller =
        new ReviewController(reviews, users, jobs, apps, providers, merchants, stays, properties, currentUser, com.wegotcha.backend.support.TestStaff.none());

    private final User client = User.builder().id(1L).firstName("Ron").build();
    private final User worker = User.builder().id(42L).firstName("Jonel").build();
    private final User stranger = User.builder().id(99L).build();

    @BeforeEach
    void setUp() {
        when(users.findById(1L)).thenReturn(Optional.of(client));
        when(users.findById(42L)).thenReturn(Optional.of(worker));
        when(reviews.findByReviewerIdAndWorkTypeAndWorkId(anyLong(), any(), anyLong())).thenReturn(Optional.empty());
        when(reviews.findFirstByReviewerIdAndWorkTypeInAndWorkId(anyLong(), any(), anyLong())).thenReturn(Optional.empty());
        when(reviews.findPersonal(anyLong())).thenReturn(List.of(Review.builder().rating(5).build()));
        when(reviews.providerRatingStats(any(), anyLong())).thenReturn(List.<Object[]>of(new Object[]{5.0, 1L}));
    }

    private CreateReviewRequest req(int rating) {
        return new CreateReviewRequest(rating, "ok", null);
    }

    private JobPost job(GigSourceType type, Long providerId, Long acceptedAppId) {
        JobPost j = JobPost.builder().id(10L).poster(client).status(JobStatus.COMPLETED)
            .sourceType(type).targetProviderId(providerId).acceptedApplicationId(acceptedAppId).build();
        when(jobs.findById(10L)).thenReturn(Optional.of(j));
        return j;
    }

    private void acceptedApp(JobPost j) {
        Application a = Application.builder().id(77L).applicant(worker).job(j).status(ApplicationStatus.ACCEPTED).build();
        when(apps.findById(77L)).thenReturn(Optional.of(a));
        when(apps.existsByJobIdAndApplicantIdAndStatusIn(eq(10L), eq(42L), any())).thenReturn(true);
    }

    private ServiceProvider provider() {
        ServiceProvider p = ServiceProvider.builder().id(5L).owner(worker).build();
        when(providers.findById(5L)).thenReturn(Optional.of(p));
        when(providers.existsByIdAndOwnerId(5L, 42L)).thenReturn(true);
        return p;
    }

    private Review saved() {
        ArgumentCaptor<Review> c = ArgumentCaptor.forClass(Review.class);
        verify(reviews).save(c.capture());
        return c.getValue();
    }

    // --- stay reviews ---

    private StayBooking completedStay() {
        Property property = Property.builder().id(3L).owner(worker).name("Villa").ratingAverage(0.0).ratingCount(0).build();
        StayBooking booking = StayBooking.builder().id(12L).guest(client).property(property).status(StayStatus.COMPLETED).build();
        when(stays.findById(12L)).thenReturn(Optional.of(booking));
        when(reviews.propertyRatingStats(3L)).thenReturn(List.<Object[]>of(new Object[]{4.0, 2L}));
        return booking;
    }

    @Test
    void photosAreKeptWhenAnOlderAppEditsAndClearedWhenAsked() {
        completedStay();
        when(currentUser.requireNonAdmin()).thenReturn(client);
        String photo = "https://res.cloudinary.com/demo/image/upload/a.jpg";
        com.wegotcha.backend.common.UploadUrl.configure("cloudinary://k:s@demo");
        assertEquals(List.of(photo), controller.rateStay(12L, new CreateReviewRequest(5, "ok", List.of(photo))).getPhotos());

        Review old = Review.builder().id(1L).photos(List.of(photo)).build();
        when(reviews.findByReviewerIdAndWorkTypeAndWorkId(1L, Review.WorkType.STAY, 12L)).thenReturn(Optional.of(old));
        controller.rateStay(12L, req(4));
        assertEquals(List.of(photo), old.getPhotos());
        controller.rateStay(12L, new CreateReviewRequest(4, "ok", List.of()));
        assertEquals(List.of(), old.getPhotos());
    }

    @Test
    void photosFromElsewhereOrTooManyAreRefused() {
        completedStay();
        when(currentUser.requireNonAdmin()).thenReturn(client);
        String photo = "https://res.cloudinary.com/demo/image/upload/a.jpg";
        for (List<String> bad : List.of(List.of("https://evil.test/a.jpg"), List.of(photo, photo, photo, photo, photo))) {
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> controller.rateStay(12L, new CreateReviewRequest(5, "ok", bad))).getStatusCode());
        }
        verify(reviews, never()).save(any());
    }

    @Test
    void stayMustBeCompletedToRate() {
        StayBooking booking = completedStay();
        booking.setStatus(StayStatus.CHECKED_IN);
        when(currentUser.requireNonAdmin()).thenReturn(client);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> controller.rateStay(12L, req(5)));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(reviews, never()).save(any());
    }

    @Test
    void guestReviewRatesOwnerAndProperty() {
        StayBooking booking = completedStay();
        when(currentUser.requireNonAdmin()).thenReturn(client);

        controller.rateStay(12L, req(5));

        Review saved = saved();
        assertEquals(Review.WorkType.STAY, saved.getWorkType());
        assertEquals(12L, saved.getWorkId());
        assertEquals(42L, saved.getRevieweeId());
        assertEquals(4.0, booking.getProperty().getRatingAverage());
        assertEquals(2, booking.getProperty().getRatingCount());
        verify(properties).save(booking.getProperty());
        verify(users).save(worker); // the owner's own user rating is recomputed too
    }

    @Test
    void ownerReviewLandsOnTheGuestAndLeavesThePropertyAlone() {
        completedStay();
        when(currentUser.requireNonAdmin()).thenReturn(worker);

        controller.rateStay(12L, req(4));

        Review saved = saved();
        assertEquals(1L, saved.getRevieweeId());
        verify(properties, never()).save(any());
        verify(reviews, never()).propertyRatingStats(anyLong());
    }

    @Test
    void strangerCannotRateAStay() {
        completedStay();
        when(currentUser.requireNonAdmin()).thenReturn(stranger);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> controller.rateStay(12L, req(5)));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void secondReviewByTheSameRaterUpdatesInsteadOfDuplicating() {
        completedStay();
        when(currentUser.requireNonAdmin()).thenReturn(client);
        Review existing = Review.builder().id(50L).workType(Review.WorkType.STAY).workId(12L)
            .reviewer(client).revieweeId(42L).rating(3).build();
        when(reviews.findByReviewerIdAndWorkTypeAndWorkId(1L, Review.WorkType.STAY, 12L))
            .thenReturn(Optional.of(existing));

        controller.rateStay(12L, req(5));

        Review saved = saved();
        assertSame(existing, saved);
        assertEquals(5, saved.getRating());
        verify(reviews, times(1)).save(any());
    }

    @Test
    void merchantDeliveryClientRatesAcceptedRider() {
        acceptedApp(job(GigSourceType.MERCHANT, 5L, 77L));
        when(merchants.findById(5L)).thenReturn(Optional.of(Merchant.builder().id(5L).build()));
        when(currentUser.requireNonAdmin()).thenReturn(client);

        controller.createLegacy(10L, req(5));

        assertEquals(42L, saved().getRevieweeId());
        verify(users, never()).findById(5L);
    }

    @Test
    void merchantGigRatingLeavesTheStoreScoreToOrderRatings() {
        acceptedApp(job(GigSourceType.MERCHANT, 5L, 77L));
        Merchant m = Merchant.builder().id(5L).build();
        when(merchants.findById(5L)).thenReturn(Optional.of(m));
        when(currentUser.requireNonAdmin()).thenReturn(client);

        controller.createLegacy(10L, req(5));

        verify(merchants, never()).save(any());
    }

    @Test
    void serviceBookingClientRatesProviderOwner() {
        job(GigSourceType.SERVICE, 5L, null);
        ServiceProvider p = provider();
        when(currentUser.requireNonAdmin()).thenReturn(client);

        controller.createLegacy(10L, req(5));

        assertEquals(42L, saved().getRevieweeId());
        assertEquals(5.0, p.getRatingAverage());
        assertEquals(1, p.getRatingCount());
        verify(providers).save(p);
        verify(users, never()).findById(5L);
    }

    @Test
    void serviceOwnerRatesClient() {
        job(GigSourceType.SERVICE, 5L, null);
        ServiceProvider p = provider();
        when(currentUser.requireNonAdmin()).thenReturn(worker);

        controller.createLegacy(10L, req(4));

        assertEquals(1L, saved().getRevieweeId());
        verify(providers, never()).save(p);
    }

    @Test
    void standardGigWorkerRatesClient() {
        acceptedApp(job(GigSourceType.STANDARD, null, 77L));
        when(currentUser.requireNonAdmin()).thenReturn(worker);

        controller.createLegacy(10L, req(4));

        assertEquals(1L, saved().getRevieweeId());
    }

    @Test
    void strangerGets403() {
        acceptedApp(job(GigSourceType.MERCHANT, 5L, 77L));
        when(currentUser.requireNonAdmin()).thenReturn(stranger);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.createLegacy(10L, req(4)));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
    }

    @Test
    void openJobGets409() {
        job(GigSourceType.STANDARD, null, 77L).setStatus(JobStatus.OPEN);
        when(currentUser.requireNonAdmin()).thenReturn(client);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.createLegacy(10L, req(4)));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
    }

    @Test
    void rerateUpdatesExisting() {
        acceptedApp(job(GigSourceType.STANDARD, null, 77L));
        when(currentUser.requireNonAdmin()).thenReturn(client);
        Review existing = Review.builder().id(3L).reviewer(client).revieweeId(42L).rating(5)
            .workType(Review.WorkType.STANDARD).workId(10L).build();
        when(reviews.findFirstByReviewerIdAndWorkTypeInAndWorkId(eq(1L), any(), eq(10L))).thenReturn(Optional.of(existing));

        controller.createLegacy(10L, req(3));

        assertSame(existing, saved());
        assertEquals(3, existing.getRating());
    }

    @Test
    void mineReturnsMyReviewOnly() {
        when(currentUser.requireNonAdmin()).thenReturn(client);
        Review mine = Review.builder().id(3L).reviewer(client).revieweeId(42L).rating(4)
            .workType(Review.WorkType.STANDARD).workId(10L).build();
        when(reviews.findFirstByReviewerIdAndWorkTypeInAndWorkId(eq(1L), any(), eq(10L))).thenReturn(Optional.of(mine));
        when(reviews.findFirstByReviewerIdAndWorkTypeInAndWorkId(eq(1L), any(), eq(11L))).thenReturn(Optional.empty());

        ReviewDTO dto = controller.mine(10L);
        assertEquals(4, dto.getRating());
        assertEquals(3L, dto.getId());
        assertNull(controller.mine(11L));
    }

    @Test
    void rerateFixesLegacyDirectBookingReview() {
        acceptedApp(job(GigSourceType.STANDARD, null, 77L));
        when(currentUser.requireNonAdmin()).thenReturn(client);
        User wronglyRated = User.builder().id(5L).build();
        when(users.findById(5L)).thenReturn(Optional.of(wronglyRated));
        when(reviews.findPersonal(5L)).thenReturn(List.of());
        Review legacy = Review.builder().id(3L).reviewer(client).revieweeId(5L).rating(5)
            .workType(Review.WorkType.DIRECT_BOOKING).workId(10L).build();
        when(reviews.findFirstByReviewerIdAndWorkTypeInAndWorkId(eq(1L), any(), eq(10L))).thenReturn(Optional.of(legacy));

        controller.createLegacy(10L, req(4));

        assertSame(legacy, saved());
        assertEquals(Review.WorkType.STANDARD, legacy.getWorkType());
        assertEquals(42L, legacy.getRevieweeId());
        assertEquals(0, wronglyRated.getRatingCount());
        verify(users).save(wronglyRated);
    }

    @Test
    void workItemsRouteIgnoresClientWorkType() {
        acceptedApp(job(GigSourceType.MERCHANT, 5L, 77L));
        when(merchants.findById(5L)).thenReturn(Optional.of(Merchant.builder().id(5L).build()));
        when(currentUser.requireNonAdmin()).thenReturn(client);

        controller.rateWorkItem(Review.WorkType.DIRECT_BOOKING, 10L, req(5));

        Review r = saved();
        assertEquals(42L, r.getRevieweeId());
        assertEquals(Review.WorkType.STANDARD, r.getWorkType());
    }

    @Test
    void workItemsRouteRejectsInvite() {
        when(currentUser.requireNonAdmin()).thenReturn(client);
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> controller.rateWorkItem(Review.WorkType.INVITE, 77L, req(5)));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        verify(reviews, never()).save(any());
    }
}
