package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.mapper.ApplicationMapper;
import com.wegotcha.backend.repository.StayBookingRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

/** Status changes for a stay. CONFIRMED, CHECKED_IN and PENDING hold rooms. */
@Service
@RequiredArgsConstructor
public class StayLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(StayLifecycleService.class);
    private static final int AUTO_COMPLETE_DAYS_AFTER_CHECKOUT = 3;

    private final StayBookingRepository bookingRepo;
    private final ChatNotificationService chatNotifications;
    private final StayAutoCompleteStep completionStep;
    private final com.wegotcha.backend.repository.ReportRepository reportRepo;

    /** One entry point for both sides: the guest cancels their booking, the owner cancels with a reason. */
    @Transactional
    public StayBooking cancel(User user, Long bookingId, String reason) {
        StayBooking booking = locked(bookingId);
        if (booking.getGuest().getId().equals(user.getId())) {
            cancelAsGuest(booking, user);
        } else if (booking.getProperty().getOwner().getId().equals(user.getId())) {
            cancelAsOwner(booking, user, reason);
        } else {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return booking;
    }

    private void cancelAsGuest(StayBooking booking, User guest) {
        if (booking.getStatus() != StayStatus.PENDING && booking.getStatus() != StayStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a pending or confirmed stay can be cancelled");
        }
        if (!ManilaTime.today().isBefore(booking.getCheckIn())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A stay can only be cancelled before its check-in date");
        }
        cancelBooking(booking, guest, null);
        chatNotifications.postStayNotice(booking, fullName(guest) + " cancelled the stay. The rooms are free again.",
                booking.getProperty().getOwner());
    }

    private void cancelAsOwner(StayBooking booking, User owner, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A cancellation reason is required");
        }
        if (booking.getStatus() != StayStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a confirmed stay can be cancelled");
        }
        cancelBooking(booking, owner, reason.trim());
        Property property = booking.getProperty();
        property.setOwnerCancellationCount((property.getOwnerCancellationCount() == null ? 0 : property.getOwnerCancellationCount()) + 1);
        chatNotifications.postStayNotice(booking, "The property cancelled your stay: " + reason.trim(), booking.getGuest());
    }

    /** The owner accepts a pending request: it becomes a confirmed booking. */
    @Transactional
    public void confirm(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireOwner(booking, owner);
        requirePending(booking, "Only a pending request can be confirmed");
        if (booking.getCounterParty() == StayCounterParty.OWNER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Waiting for the guest to reply to your price");
        }
        applyPendingCounter(booking);
        booking.setStatus(StayStatus.CONFIRMED);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, "The property confirmed your stay. On check-in day, open My stays and show your check-in code.", booking.getGuest());
    }

    /**
     * The side that did not send the pending counter agrees to it: the stay is confirmed at the counter total.
     * The price applies to this booking only; the room's listing price is never touched.
     */
    @Transactional
    public void acceptCounter(User user, Long bookingId, Integer seenRound) {
        StayBooking booking = locked(bookingId);
        StayCounterParty role = roleOf(booking, user);
        requirePending(booking, "This request is no longer open for negotiation");
        if (booking.getCounterParty() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "There is no price waiting for a reply");
        }
        if (booking.getCounterParty() == role) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Waiting for the other side to reply to your price");
        }
        requireCurrent(booking, seenRound);
        applyPendingCounter(booking);
        booking.setStatus(StayStatus.CONFIRMED);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        StayBooking b = booking;
        chatNotifications.postStayNotice(b, "The price of " + b.getTotalPrice() + " was agreed and the stay is confirmed. On check-in day, the guest shows a check-in code from My stays.",
                role == StayCounterParty.OWNER ? b.getGuest() : b.getProperty().getOwner());
    }

    /**
     * Sends a new total for this one booking. The owner opens (PENDING, no counter) or answers the guest's counter;
     * the guest only answers the owner's counter. Capped at MAX_OFFER_ROUNDS counters.
     */
    @Transactional
    public void counter(User user, Long bookingId, Double totalPrice, String note, Integer seenRound) {
        StayBooking booking = locked(bookingId);
        StayCounterParty role = roleOf(booking, user);
        requirePending(booking, "This request is no longer open for negotiation");
        if (!booking.isNegotiable()) throw new ResponseStatusException(HttpStatus.CONFLICT, "This booking is at a fixed price.");
        StayCounterParty pendingFrom = booking.getCounterParty();
        boolean myTurn = role == StayCounterParty.OWNER ? pendingFrom != StayCounterParty.OWNER : pendingFrom == StayCounterParty.OWNER;
        if (!myTurn) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, pendingFrom == role
                    ? "Waiting for the other side to reply to your price" : "Wait for the host to reply first");
        }
        requireCurrent(booking, seenRound);
        if (booking.getCounterRound() >= ApplicationMapper.MAX_OFFER_ROUNDS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Counteroffer limit reached. Accept or decline the current price.");
        }
        if (totalPrice == null || !Double.isFinite(totalPrice) || totalPrice < 1 || totalPrice > 1_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Offer must be between 1 and 1,000,000");
        }
        double amount = Math.round(totalPrice * 100) / 100.0;
        double onTable = booking.getCounterTotal() != null ? booking.getCounterTotal() : booking.getTotalPrice();
        if (amount == onTable) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is already the price on the table. Accept it instead.");
        }
        String trimmed = note == null || note.isBlank() ? null : note.trim();
        if (trimmed != null && trimmed.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Note must be 500 characters or fewer");
        }
        booking.setCounterTotal(amount);
        booking.setCounterParty(role);
        booking.setCounterRound(booking.getCounterRound() + 1);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, "Counter offer: " + amount + " for the stay"
                + (trimmed == null ? "." : ". " + trimmed),
                role == StayCounterParty.OWNER ? booking.getGuest() : booking.getProperty().getOwner());
    }

    private void applyPendingCounter(StayBooking booking) {
        if (booking.getCounterTotal() != null) {
            booking.setTotalPrice(booking.getCounterTotal());
            Integer pct = booking.getServiceFeePercent() != null
                ? booking.getServiceFeePercent() : booking.getProperty().getCompletionFeePercent();
            booking.setServiceFeePercent(ServiceFee.percent(pct));
            booking.setServiceFee((double) ServiceFee.amount(booking.getTotalPrice(), pct));
        }
        booking.setCounterTotal(null);
        booking.setCounterParty(null);
    }

    private static StayCounterParty roleOf(StayBooking booking, User user) {
        if (booking.getProperty().getOwner().getId().equals(user.getId())) return StayCounterParty.OWNER;
        if (booking.getGuest().getId().equals(user.getId())) return StayCounterParty.GUEST;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the guest or the property owner can negotiate");
    }

    private static void requireCurrent(StayBooking booking, Integer seenRound) {
        if (seenRound != null && !seenRound.equals(booking.getCounterRound())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This offer has changed. Refresh to see the latest price.");
        }
    }

    /** The owner turns down a pending request. A reason is required and the property is not penalised. */
    @Transactional
    public void decline(User owner, Long bookingId, String reason) {
        StayBooking booking = locked(bookingId);
        requireOwner(booking, owner);
        requirePending(booking, "Only a pending request can be declined");
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reason is required");
        }
        cancelBooking(booking, owner, reason.trim());
        chatNotifications.postStayNotice(booking, "The property declined your request: " + reason.trim(),
                booking.getGuest());
    }

    @Transactional
    public void checkIn(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireOwner(booking, owner);
        if (booking.getStatus() != StayStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a confirmed stay can be checked in");
        }
        if (ManilaTime.today().isBefore(booking.getCheckIn())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The check-in date has not arrived");
        }
        booking.setStatus(StayStatus.CHECKED_IN);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, "Checked in. Enjoy your stay.", booking.getGuest());
    }

    @Transactional
    public void complete(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireOwner(booking, owner);
        if (booking.getStatus() == StayStatus.COMPLETED) return; // idempotent: a repeated press is not an error
        if (booking.getStatus() != StayStatus.CHECKED_IN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a checked-in stay can be completed");
        }
        if (ManilaTime.today().isBefore(booking.getCheckOut())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The check-out date has not arrived");
        }
        completionStep.finish(booking);
    }

    @Transactional
    public void noShow(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireOwner(booking, owner);
        if (booking.getStatus() != StayStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a confirmed stay can be marked as a no-show");
        }
        if (ManilaTime.today().isBefore(booking.getCheckIn())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The check-in date has not arrived");
        }
        booking.setStatus(StayStatus.NO_SHOW);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, "The property marked this stay as a no-show.", booking.getGuest());
    }

    /** The guest arrived and no host was there: the stay ends, the rooms free up and an admin gets the report. */
    @Transactional
    public void hostNoShow(User guest, Long bookingId) {
        StayBooking booking = locked(bookingId);
        if (!booking.getGuest().getId().equals(guest.getId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (booking.getStatus() != StayStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can only report a missing host before check-in");
        }
        if (ManilaTime.today().isBefore(booking.getCheckIn())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The check-in date has not arrived");
        }
        cancelBooking(booking, guest, "The guest says the host was not there");
        Property property = booking.getProperty();
        reportRepo.save(Report.builder().reporter(guest).targetUser(property.getOwner())
                .type(ReportType.LISTING_REPORT).targetKind("PROPERTY").targetId(property.getId())
                .reason("OTHER").note("Guest says the host was not there for stay #" + booking.getId())
                .status(ReportStatus.PENDING).reportedAt(ManilaTime.now()).build());
        chatNotifications.postStayNotice(booking, "The guest reported that the host was not there. The stay is closed and admin was told.",
                property.getOwner());
    }

    /** Closes stays nobody closed 3 days after checkout, one transaction per stay. Returns how many it completed. */
    @Scheduled(fixedDelay = 3_600_000)
    public int autoCompleteDue() {
        LocalDate cutoff = ManilaTime.today().minusDays(AUTO_COMPLETE_DAYS_AFTER_CHECKOUT);
        int completed = 0;
        for (Long id : bookingRepo.findDueForAutoCompleteIds(cutoff)) {
            try {
                if (completionStep.autoComplete(id, AUTO_COMPLETE_DAYS_AFTER_CHECKOUT)) completed++;
            } catch (RuntimeException e) {
                log.error("Auto-complete of stay #{} failed; continuing with the rest", id, e);
            }
        }
        return completed;
    }

    /** Cancels pending requests nobody answered within 24 hours or before check-in. Returns how many it expired. */
    @Scheduled(fixedDelay = 3_600_000)
    public int expirePendingDue() {
        int expired = 0;
        for (Long id : bookingRepo.findExpiredPendingIds(ManilaTime.now().minusHours(24), ManilaTime.today())) {
            try {
                if (completionStep.expirePending(id)) expired++;
            } catch (RuntimeException e) {
                log.error("Expiry of stay request #{} failed; continuing with the rest", id, e);
            }
        }
        return expired;
    }

    /** Admin moderation: cancels the still-upcoming confirmed stays of a property. Checked-in stays stay as they are. */
    @Transactional
    public int cancelFutureForProperty(Property property, String reason) {
        List<StayBooking> future = bookingRepo.findFutureConfirmedByPropertyId(property.getId(), ManilaTime.today());
        for (StayBooking booking : future) {
            cancelBooking(booking, null, reason);
            chatNotifications.postStayNotice(booking, "The property cancelled your stay: " + reason, booking.getGuest());
        }
        return future.size();
    }

    private void cancelBooking(StayBooking booking, User cancelledBy, String reason) {
        booking.setStatus(StayStatus.CANCELLED);
        booking.setCancelledBy(cancelledBy);
        booking.setCancelledAt(ManilaTime.now());
        booking.setCancelReason(reason);
        booking.setCounterTotal(null);
        booking.setCounterParty(null);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
    }

    private StayBooking locked(Long bookingId) {
        return bookingRepo.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static void requirePending(StayBooking booking, String message) {
        if (booking.getStatus() != StayStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, message);
        }
    }

    private static void requireOwner(StayBooking booking, User user) {
        if (!booking.getProperty().getOwner().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the property owner can do this");
        }
    }

    private static String fullName(User user) {
        return ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
    }
}
