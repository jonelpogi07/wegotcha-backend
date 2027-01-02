package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.temporal.ChronoUnit;

/** One side shows a code, the side that arrives enters it. That proves both were there. */
@Service
@RequiredArgsConstructor
public class ArrivalCodeService {
    public static final String CODE_REQUIRED = "This now needs the other person's QR code or PIN. Update your app to enter it.";
    static final int MAX_ATTEMPTS = 5;
    static final int LOCK_MINUTES = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ArrivalCodeRepository codes;
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final MerchantOrderRepository orderRepo;
    private final StayBookingRepository stayRepo;
    private final CurrentUser currentUser;
    private final NotificationService notifications;
    private final EntityManager entityManager;
    private final BusinessStaffService staff;

    private record Meeting(User shows, User enters, boolean open) {}

    private Meeting meeting(ArrivalCode.Kind kind, Long id) {
        return switch (kind) {
            case GIG -> {
                JobPost j = jobRepo.findById(id).orElseThrow(ArrivalCodeService::notFound);
                yield new Meeting(j.getPoster(), hired(j), j.getStatus() == JobStatus.IN_PROGRESS && j.getArrivedAt() == null);
            }
            case PICKUP -> {
                MerchantOrder o = orderRepo.findById(id).orElseThrow(ArrivalCodeService::notFound);
                yield new Meeting(o.getMerchant().getOwner(), rider(o), o.getStatus() == MerchantOrderStatus.READY_FOR_PICKUP);
            }
            case DELIVERY -> {
                MerchantOrder o = orderRepo.findById(id).orElseThrow(ArrivalCodeService::notFound);
                yield new Meeting(o.getClient(), rider(o), o.getStatus() == MerchantOrderStatus.PICKED_UP);
            }
            case STAY -> {
                StayBooking b = stayRepo.findById(id).orElseThrow(ArrivalCodeService::notFound);
                yield new Meeting(b.getGuest(), b.getProperty().getOwner(), b.getStatus() == StayStatus.CONFIRMED);
            }
        };
    }

    /** The person themself, or staff standing in for the store that shows a code or the host or provider that enters one. */
    private boolean on(User caller, ArrivalCode.Kind kind, Long id, User side) {
        if (same(caller, side)) return true;
        return switch (kind) {
            case GIG -> staff.serviceOwner(caller, jobRepo.findById(id).orElseThrow(ArrivalCodeService::notFound)) != null;
            case PICKUP -> {
                MerchantOrder o = orderRepo.findById(id).orElseThrow(ArrivalCodeService::notFound);
                yield staff.actFor(caller, BusinessKind.MERCHANT, o.getMerchant().getId(), o.getMerchant().getOwner(), false, o.getClient(), rider(o)) != null;
            }
            case STAY -> {
                StayBooking b = stayRepo.findById(id).orElseThrow(ArrivalCodeService::notFound);
                yield staff.actFor(caller, BusinessKind.PROPERTY, b.getProperty().getId(), b.getProperty().getOwner(), false, b.getGuest()) != null;
            }
            case DELIVERY -> false;
        };
    }

    private User hired(JobPost j) {
        return j.getAcceptedApplicationId() == null ? null
                : applicationRepo.findById(j.getAcceptedApplicationId()).map(Application::getApplicant).orElse(null);
    }

    private static User rider(MerchantOrder o) { return o.getRider() == null ? null : o.getRider().getUser(); }

    /** The PIN, for the side that shows it. An admin may look it up when a phone is dead or lost. */
    @Transactional
    public String show(ArrivalCode.Kind kind, Long id) {
        User caller = currentUser.get();
        Meeting m = meeting(kind, id);
        boolean shows = kind == ArrivalCode.Kind.PICKUP ? on(caller, kind, id, m.shows()) : same(caller, m.shows());
        if (caller.getRole() != Role.ADMIN && !shows) throw notFound();
        if (!m.open()) throw conflict("There is no code to show right now");
        codes.createIfMissing(kind.name(), id, String.format("%04d", RANDOM.nextInt(10_000)));
        return codes.findByKindAndRefId(kind, id).orElseThrow().getPin();
    }

    /** Checks the PIN. A wrong one is counted, so this must commit even when it refuses. */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void check(ArrivalCode.Kind kind, Long id, String pin) {
        User caller = currentUser.requireNonAdmin();
        Meeting m = meeting(kind, id);
        boolean enters = kind == ArrivalCode.Kind.PICKUP ? same(caller, m.enters()) : on(caller, kind, id, m.enters());
        if (!enters) throw notFound(); // before counting, so a stranger cannot lock the code
        if (!m.open()) throw conflict("This code was already used or is not ready yet");
        ArrivalCode code = codes.findForUpdate(kind, id)
                .orElseThrow(() -> conflict(notOpenedYet(kind)));
        var now = ManilaTime.now();
        if (code.getLockedUntil() != null && now.isBefore(code.getLockedUntil())) {
            throw conflict("Too many wrong PINs. Try again in " + (ChronoUnit.MINUTES.between(now, code.getLockedUntil()) + 1) + " min.");
        }
        if (!code.getPin().equals(pin == null ? null : pin.trim())) {
            code.setAttempts(code.getAttempts() + 1);
            int left = MAX_ATTEMPTS - code.getAttempts();
            if (left <= 0) {
                code.setAttempts(0);
                code.setLockedUntil(now.plusMinutes(LOCK_MINUTES));
            }
            codes.save(code);
            throw conflict(left <= 0 ? "Too many wrong PINs. Try again in " + LOCK_MINUTES + " min."
                    : "That PIN is not right. " + left + (left == 1 ? " try left." : " tries left."));
        }
        // The next step locks and re-reads this gig, order or stay. Without this, open-in-view hands it the copy
        // loaded here, and two scans at once could both pass (and charge the fee twice).
        entityManager.flush();
        entityManager.clear();
    }

    /** The gigster or provider is with the client. From here nobody can report a no-show. */
    @Transactional
    public void arrive(Long jobId) {
        JobPost j = jobRepo.findByIdForUpdate(jobId).orElseThrow(ArrivalCodeService::notFound);
        if (j.getArrivedAt() != null) return;
        if (j.getStatus() != JobStatus.IN_PROGRESS) throw conflict("This gig is no longer in progress");
        j.setArrivedAt(ManilaTime.now());
        j.setSaidHappenedAt(null); // the code settles it
        jobRepo.save(j);
        User caller = currentUser.requireNonAdmin();
        if (staff.serviceOwner(caller, j) != null) {
            staff.log(caller, BusinessKind.SERVICE, j.getTargetProviderId(), hired(j), "Used the arrival code for \"" + j.getTitle() + "\"");
        }
        notifications.notify(j.getPoster(), hired(j), NotificationType.GIG, "Arrival confirmed",
                "Your code for \"" + j.getTitle() + "\" was used. Mark the gig as completed when the work is done.",
                "/jobs/" + jobId, "arrived:" + jobId);
    }

    private static String notOpenedYet(ArrivalCode.Kind kind) {
        return switch (kind) {
            case GIG -> "Ask the client to open this gig and tap Show arrival code.";
            case PICKUP -> "Ask the store to open this order and tap Show pickup code.";
            case DELIVERY -> "Ask the client to open this order and tap Show delivery code. It is a new PIN, not the store's pickup PIN.";
            case STAY -> "Ask the guest to open this stay and tap Show check-in code.";
        };
    }

    private static boolean same(User a, User b) { return b != null && a.getId().equals(b.getId()); }

    public static ResponseStatusException codeRequired() { return conflict(CODE_REQUIRED); }

    private static ResponseStatusException conflict(String msg) { return new ResponseStatusException(HttpStatus.CONFLICT, msg); }

    private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"); }
}
