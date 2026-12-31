package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.PartnerRiderDTO;
import com.wegotcha.backend.dto.PartnerRiderRequest;
import com.wegotcha.backend.dto.RiderModerationRequest;
import com.wegotcha.backend.repository.PartnerRiderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PartnerRiderService {
    private final PartnerRiderRepository riders;
    private final SystemSettingsService settings;
    private final NotificationService notifications;
    private final RiderOrderReleaser releaser;
    private final CurrentUser currentUser;

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static ResponseStatusException conflict(String m) { return new ResponseStatusException(HttpStatus.CONFLICT, m); }
    private static ResponseStatusException forbidden(String m) { return new ResponseStatusException(HttpStatus.FORBIDDEN, m); }

    private static String trim(String s) { return s == null ? "" : s.trim(); }

    private void validate(User user, PartnerRiderRequest r) {
        if (r.getVehicleType() == null) throw bad("Vehicle type is required");
        if (r.getVehicleType() == RiderVehicleType.MOTORCYCLE && trim(r.getPlateNumber()).isEmpty())
            throw bad("Plate number is required for motorcycles");
        if (!user.hasGcash()) throw bad("Add your GCash account first. Open Profile, then GCash account.");
    }

    private void apply(PartnerRider p, PartnerRiderRequest r) {
        String plate = trim(r.getPlateNumber()).toUpperCase(java.util.Locale.ROOT);
        p.setVehicleType(r.getVehicleType());
        p.setPlateNumber(plate.isEmpty() ? null : plate);
        p.setUpdatedAt(ManilaTime.now());
    }

    @Transactional
    public PartnerRiderDTO apply(PartnerRiderRequest req) {
        User user = currentUser.requireNonAdmin();
        if (!Boolean.TRUE.equals(settings.getOrCreate().getRidersEnabled()))
            throw forbidden("Partner Riders are not available right now");
        CurrentUser.requireIdVerified(user);
        validate(user, req);
        if (riders.findByUserId(user.getId()).isPresent()) throw conflict("You already have a rider application");
        PartnerRider p = PartnerRider.builder().user(user).build();
        apply(p, req);
        try {
            return PartnerRiderDTO.from(riders.saveAndFlush(p));
        } catch (DataIntegrityViolationException e) { // racing double-submit hits uk_partner_rider_user
            throw conflict("You already have a rider application");
        }
    }

    @Transactional
    public PartnerRiderDTO resubmit(PartnerRiderRequest req) {
        User user = currentUser.requireNonAdmin();
        PartnerRider p = riders.findByUserId(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No rider application found"));
        if (p.getStatus() != PartnerRiderStatus.REJECTED) throw conflict("This application can't be changed now");
        CurrentUser.requireIdVerified(user);
        validate(user, req);
        apply(p, req);
        p.setStatus(PartnerRiderStatus.PENDING_ADMIN);
        p.setAdminNote(null);
        return PartnerRiderDTO.from(riders.save(p));
    }

    @Transactional(readOnly = true)
    public Optional<PartnerRiderDTO> me() {
        return riders.findByUserId(currentUser.requireNonAdmin().getId()).map(PartnerRiderDTO::from);
    }

    public PartnerRider requireActiveRider(User user) {
        return riders.findByUserId(user.getId())
                .filter(r -> r.getStatus() == PartnerRiderStatus.APPROVED)
                .orElseThrow(() -> forbidden("You're not an approved rider"));
    }

    /** A suspended rider takes nothing new, but still finishes the orders they already hold. */
    public PartnerRider requireRider(User user) {
        return riders.findByUserId(user.getId())
                .filter(r -> r.getStatus() == PartnerRiderStatus.APPROVED || r.getStatus() == PartnerRiderStatus.SUSPENDED)
                .orElseThrow(() -> forbidden("You're not an approved rider"));
    }

    @Transactional
    public PartnerRiderDTO setAvailable(boolean available) {
        PartnerRider p = requireActiveRider(currentUser.requireNonAdmin());
        if (available) CurrentUser.requireIdVerified(p.getUser());
        p.setIsAvailable(available);
        p.setUpdatedAt(ManilaTime.now());
        return PartnerRiderDTO.from(riders.save(p));
    }

    @Transactional
    public boolean updateLocation(double lat, double lng) {
        GeoUtil.requireValidPin(lat, lng, true);
        PartnerRider p = requireRider(currentUser.requireNonAdmin());
        var now = ManilaTime.now();
        p.setLastLat(lat);
        p.setLastLng(lng);
        p.setLocationUpdatedAt(now);
        p.setUpdatedAt(now);
        riders.save(p);
        return releaser.trackWait(p.getId(), lat, lng);
    }

    @Transactional
    public PartnerRiderDTO moderate(Long id, RiderModerationRequest req) {
        User admin = currentUser.get();
        PartnerRider p = riders.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider not found"));
        String note = trim(req.getNote());
        if ((req.getAction() == RiderModerationRequest.Action.REJECT || req.getAction() == RiderModerationRequest.Action.SUSPEND)
                && note.isEmpty())
            throw bad("A note is required");
        PartnerRiderStatus s = p.getStatus();
        String title;
        switch (req.getAction()) {
            case APPROVE -> {
                requireState(s == PartnerRiderStatus.PENDING_ADMIN);
                if (p.getUser().getIdVerifiedAt() == null) throw conflict("Approve their ID first");
                p.setStatus(PartnerRiderStatus.APPROVED);
                p.setAdminNote(null);
                title = "You're now an approved Partner Rider";
            }
            case REJECT -> {
                requireState(s == PartnerRiderStatus.PENDING_ADMIN);
                p.setStatus(PartnerRiderStatus.REJECTED);
                p.setAdminNote(note);
                title = "Your Partner Rider application was rejected";
            }
            case SUSPEND -> {
                requireState(s == PartnerRiderStatus.APPROVED);
                p.setStatus(PartnerRiderStatus.SUSPENDED);
                p.setIsAvailable(false);
                p.setAdminNote(note);
                title = "Your Partner Rider account was suspended";
            }
            default -> {
                requireState(s == PartnerRiderStatus.SUSPENDED);
                p.setStatus(PartnerRiderStatus.APPROVED);
                p.setAdminNote(null);
                title = "Your Partner Rider account was reinstated";
            }
        }
        var now = ManilaTime.now();
        p.setReviewedBy(admin.getId());
        p.setReviewedAt(now);
        p.setUpdatedAt(now);
        riders.save(p);
        if (req.getAction() == RiderModerationRequest.Action.SUSPEND) releaser.releasePrePayment(p.getId());
        notifications.notify(p.getUser(), admin, NotificationType.ACCOUNT, title, p.getAdminNote(), "/rider",
                "rider-" + p.getId() + "-" + req.getAction() + "-" + now);
        return PartnerRiderDTO.from(p);
    }

    private static void requireState(boolean ok) {
        if (!ok) throw conflict("This application can't be changed now");
    }

    @Transactional(readOnly = true)
    public Page<PartnerRiderDTO> list(PartnerRiderStatus status, int page) {
        PageRequest pr = PageRequest.of(Math.max(page, 0), 20, Sort.by(Sort.Order.desc("createdAt")));
        return (status == null ? riders.findAll(pr) : riders.findByStatus(status, pr)).map(PartnerRiderDTO::from);
    }

    /** True when any approved rider (available or not) last reported within the dispatch radius, or when the admin switched this check off. */
    public boolean hasCoverage(double lat, double lng) {
        if (!Boolean.TRUE.equals(settings.getOrCreate().getRiderNearRequired())) return true;
        double radius = settings.getOrCreate().getRiderDispatchRadiusKm();
        return riders.findByStatusAndLastLatIsNotNullAndLastLngIsNotNull(PartnerRiderStatus.APPROVED).stream()
                .anyMatch(r -> GeoUtil.haversineKm(lat, lng, r.getLastLat(), r.getLastLng()) <= radius);
    }

    /** Approved, available riders within radiusKm, nearest first. */
    public List<PartnerRider> nearbyAvailable(double lat, double lng, double radiusKm) {
        return riders.findByStatusAndLastLatIsNotNullAndLastLngIsNotNull(PartnerRiderStatus.APPROVED).stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsAvailable()))
                .filter(r -> GeoUtil.haversineKm(lat, lng, r.getLastLat(), r.getLastLng()) <= radiusKm)
                .sorted(Comparator.comparingDouble(r -> GeoUtil.haversineKm(lat, lng, r.getLastLat(), r.getLastLng())))
                .toList();
    }
}
