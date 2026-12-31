package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.PartnerRiderRequest;
import com.wegotcha.backend.dto.RiderModerationRequest;
import com.wegotcha.backend.repository.PartnerRiderRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PartnerRiderServiceTest {
    private static String prevCloud;
    @BeforeAll static void cloud() {
        prevCloud = UploadUrl.configuredCloudName();
        UploadUrl.configure("cloudinary://k:s@c");
    }
    @AfterAll static void restoreCloud() {
        // A blank previous value must stay blank, not become the literal cloud name "null".
        UploadUrl.configure(prevCloud == null || prevCloud.isBlank() ? null : "cloudinary://k:s@" + prevCloud);
    }

    private final PartnerRiderRepository repo = mock(PartnerRiderRepository.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final RiderOrderReleaser releaser = mock(RiderOrderReleaser.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final PartnerRiderService svc = new PartnerRiderService(repo, settings, notifications, releaser, currentUser);

    private final User user = User.builder().id(1L).idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now())
            .gcashAccountName("Juan Dela Cruz").gcashNumber("09171234567").gcashQrUrl("https://res.cloudinary.com/c/qr.jpg").build();
    private final User admin = User.builder().id(99L).build();
    private final SystemSettings cfg = new SystemSettings();

    PartnerRiderServiceTest() {
        when(currentUser.requireNonAdmin()).thenReturn(user);
        when(currentUser.get()).thenReturn(admin);
        when(settings.getOrCreate()).thenReturn(cfg);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
    }

    private PartnerRiderRequest req(Consumer<PartnerRiderRequest> tweak) {
        PartnerRiderRequest r = new PartnerRiderRequest();
        r.setVehicleType(RiderVehicleType.MOTORCYCLE);
        r.setPlateNumber("ab 1234");
        tweak.accept(r);
        return r;
    }

    private PartnerRider rider(PartnerRiderStatus s) {
        PartnerRider p = PartnerRider.builder().id(5L).user(user).status(s).vehicleType(RiderVehicleType.BICYCLE).build();
        when(repo.findById(5L)).thenReturn(Optional.of(p));
        when(repo.findByUserId(1L)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void ridersNeedAVerifiedIdToApplyOrGoOnline() {
        user.setIdVerifiedAt(null);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> svc.apply(req(r -> {}))).getStatusCode().value());
        rider(PartnerRiderStatus.APPROVED);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> svc.setAvailable(true)).getStatusCode().value());
        svc.setAvailable(false); // going offline always works
    }

    private RiderModerationRequest mod(RiderModerationRequest.Action a, String note) {
        RiderModerationRequest m = new RiderModerationRequest();
        m.setAction(a); m.setNote(note);
        return m;
    }

    private static HttpStatus status(Runnable r) {
        return (HttpStatus) assertThrows(ResponseStatusException.class, r::run).getStatusCode();
    }

    @Test void applyCreatesPendingRiderWithNormalizedPlate() {
        var dto = svc.apply(req(r -> {}));
        assertEquals(PartnerRiderStatus.PENDING_ADMIN, dto.status());
        assertEquals("AB 1234", dto.plateNumber());
        assertFalse(dto.isAvailable());
    }

    @Test void motorcycleNeedsPlateButBicycleDoesNot() {
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> svc.apply(req(r -> r.setPlateNumber("  ")))));
        assertNull(svc.apply(req(r -> { r.setVehicleType(RiderVehicleType.BICYCLE); r.setPlateNumber(null); })).plateNumber());
    }

    @Test void aSavedGcashAccountIsRequired() {
        assertEquals("09171234567", svc.apply(req(r -> {})).gcashNumber());
        user.setGcashQrUrl(null);
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> svc.apply(req(r -> {}))));
    }

    @Test void adminCannotApply() {
        when(currentUser.requireNonAdmin()).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN));
        assertEquals(HttpStatus.FORBIDDEN, status(() -> svc.apply(req(r -> {}))));
    }

    @Test void applyIsBlockedWhenRidersDisabled() {
        cfg.setRidersEnabled(false);
        var e = assertThrows(ResponseStatusException.class, () -> svc.apply(req(r -> {})));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        assertEquals("Partner Riders are not available right now", e.getReason());
    }

    @Test void secondApplyIs409() {
        rider(PartnerRiderStatus.PENDING_ADMIN);
        assertEquals(HttpStatus.CONFLICT, status(() -> svc.apply(req(r -> {}))));
    }

    @Test void racingApplyMapsUniqueViolationTo409() {
        when(repo.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_partner_rider_user"));
        assertEquals(HttpStatus.CONFLICT, status(() -> svc.apply(req(r -> {}))));
    }

    @Test void resubmitOnlyFromRejected() {
        PartnerRider p = rider(PartnerRiderStatus.APPROVED);
        assertEquals(HttpStatus.CONFLICT, status(() -> svc.resubmit(req(r -> {}))));
        p.setStatus(PartnerRiderStatus.REJECTED);
        p.setAdminNote("blurry id");
        assertEquals(PartnerRiderStatus.PENDING_ADMIN, svc.resubmit(req(r -> {})).status());
        assertNull(p.getAdminNote());
    }

    @Test void rejectAndSuspendRequireNote() {
        rider(PartnerRiderStatus.PENDING_ADMIN);
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> svc.moderate(5L, mod(RiderModerationRequest.Action.REJECT, " "))));
        rider(PartnerRiderStatus.APPROVED);
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> svc.moderate(5L, mod(RiderModerationRequest.Action.SUSPEND, null))));
    }

    @Test void approveStampsReviewerAndNotifies() {
        PartnerRider p = rider(PartnerRiderStatus.PENDING_ADMIN);
        svc.moderate(5L, mod(RiderModerationRequest.Action.APPROVE, null));
        assertEquals(PartnerRiderStatus.APPROVED, p.getStatus());
        assertEquals(99L, p.getReviewedBy());
        verify(notifications).notify(eq(user), eq(admin), eq(NotificationType.ACCOUNT), anyString(), any(), anyString(), anyString());
        verifyNoInteractions(releaser);
    }

    @Test void suspendGoesOfflineAndReleasesPrePaymentOrders() {
        PartnerRider p = rider(PartnerRiderStatus.APPROVED);
        p.setIsAvailable(true);
        svc.moderate(5L, mod(RiderModerationRequest.Action.SUSPEND, "complaints"));
        assertEquals(PartnerRiderStatus.SUSPENDED, p.getStatus());
        assertFalse(p.getIsAvailable());
        verify(releaser).releasePrePayment(5L);
        svc.moderate(5L, mod(RiderModerationRequest.Action.REINSTATE, null));
        assertEquals(PartnerRiderStatus.APPROVED, p.getStatus());
    }

    @Test void illegalTransitionIs409() {
        rider(PartnerRiderStatus.REJECTED);
        assertEquals(HttpStatus.CONFLICT, status(() -> svc.moderate(5L, mod(RiderModerationRequest.Action.APPROVE, null))));
    }

    @Test void onlyApprovedRidersGoAvailableOrReportLocation() {
        PartnerRider p = rider(PartnerRiderStatus.PENDING_ADMIN);
        var e = assertThrows(ResponseStatusException.class, () -> svc.setAvailable(true));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        assertEquals("You're not an approved rider", e.getReason());
        assertEquals(HttpStatus.FORBIDDEN, status(() -> svc.updateLocation(14.6, 121.0)));
        p.setStatus(PartnerRiderStatus.APPROVED);
        assertTrue(svc.setAvailable(true).isAvailable());
        assertFalse(svc.updateLocation(14.6, 121.0), "no delivery left, so the phone stops sending");
        when(releaser.trackWait(any(), anyDouble(), anyDouble())).thenReturn(true);
        assertTrue(svc.updateLocation(14.6, 121.0));
        assertEquals(14.6, p.getLastLat());
        assertNotNull(p.getLocationUpdatedAt());
    }

    @Test void locationMustBeAValidPin() {
        rider(PartnerRiderStatus.APPROVED);
        assertEquals(HttpStatus.BAD_REQUEST, status(() -> svc.updateLocation(0, 0)));
    }

    @Test void coverageAndNearbyUseRadiusAndAvailability() {
        PartnerRider near = PartnerRider.builder().id(1L).user(user).isAvailable(true).lastLat(14.600).lastLng(121.000).build();
        PartnerRider offline = PartnerRider.builder().id(2L).user(user).isAvailable(false).lastLat(14.601).lastLng(121.000).build();
        PartnerRider far = PartnerRider.builder().id(3L).user(user).isAvailable(true).lastLat(14.900).lastLng(121.000).build();
        when(repo.findByStatusAndLastLatIsNotNullAndLastLngIsNotNull(PartnerRiderStatus.APPROVED))
                .thenReturn(List.of(far, offline, near));
        cfg.setRiderNearRequired(true);
        assertTrue(svc.hasCoverage(14.602, 121.0));
        assertFalse(svc.hasCoverage(15.5, 121.0));
        assertEquals(List.of(near), svc.nearbyAvailable(14.602, 121.0, 5));
    }

    @Test void withTheCheckOffAStoreNeedsNoRiderNear() {
        assertFalse(cfg.getRiderNearRequired());
        assertTrue(svc.hasCoverage(15.5, 121.0));
    }
}
