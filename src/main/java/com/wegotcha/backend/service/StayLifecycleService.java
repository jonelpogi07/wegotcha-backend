package com.wegotcha.backend.service;

import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.UploadUrl;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Status changes for a stay. PENDING, AWAITING_PAYMENT, CONFIRMED and CHECKED_IN hold rooms. */
@Service
@RequiredArgsConstructor
public class StayLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(StayLifecycleService.class);
    /** Room for a big property and a phone that is a little off. */
    private static final int AT_PROPERTY_METERS = 300;
    private static final int AUTO_COMPLETE_DAYS_AFTER_CHECKOUT = 3;
    private static final int NO_SHOW_HOURS = 6;
    private static final DateTimeFormatter NO_SHOW_TIME = DateTimeFormatter.ofPattern("MMM d, h:mm a", java.util.Locale.ENGLISH);

    private final StayBookingRepository bookingRepo;
    private final ChatNotificationService chatNotifications;
    private final StayAutoCompleteStep completionStep;
    private final com.wegotcha.backend.repository.ReportRepository reportRepo;
    private final BusinessStaffService staff;
    private final OpenFees openFees;
    private final org.springframework.context.ApplicationEventPublisher publisher;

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
        if (booking.getStatus() != StayStatus.PENDING && !accepted(booking)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a pending or confirmed stay can be cancelled");
        }
        if (booking.getStatus() != StayStatus.PENDING && !ManilaTime.today().isBefore(booking.getCheckIn())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A stay can only be cancelled before its check-in date");
        }
        cancelBooking(booking, guest, null, StayDownpayment.guestCancelsLate(booking));
        chatNotifications.postStayNotice(booking, fullName(guest) + " cancelled the stay. The rooms are free again." + refundNote(booking, true),
                booking.getProperty().getOwner());
    }

    private void cancelAsOwner(StayBooking booking, User owner, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A cancellation reason is required");
        }
        if (!accepted(booking)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a confirmed stay can be cancelled");
        }
        if (started(booking)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, over(booking) ? "This stay is over, so you can't cancel it. Tell us if the guest stayed"
                    : "The check-in day has passed, so you can't cancel this stay. If the guest never came, tap No-show");
        }
        cancelBooking(booking, owner, reason.trim(), false);
        hostBroke(booking);
        Property property = booking.getProperty();
        property.setOwnerCancellationCount((property.getOwnerCancellationCount() == null ? 0 : property.getOwnerCancellationCount()) + 1);
        chatNotifications.postStayNotice(booking, "The property cancelled your stay: " + reason.trim() + refundNote(booking, false), booking.getGuest());
    }

    /** The owner accepts a pending request: it becomes a confirmed booking. */
    @Transactional
    public void confirm(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireHost(booking, owner, false, "Accepted");
        requirePending(booking, "Only a pending request can be confirmed");
        if (booking.getCounterParty() == StayCounterParty.GUEST && !isOwner(booking, owner)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The guest offered another price. Only the owner can agree to it.");
        }
        if (booking.getCounterParty() == StayCounterParty.OWNER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Waiting for the guest to reply to your price");
        }
        applyPendingCounter(booking);
        accept(owner, booking);
        if (booking.getStatus() == StayStatus.AWAITING_PAYMENT) {
            chatNotifications.postStayNotice(booking, "The property accepted your request. " + payNow(booking), booking.getGuest());
            return;
        }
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
        accept(user, booking);
        StayBooking b = booking;
        if (b.getStatus() == StayStatus.AWAITING_PAYMENT) {
            String agreed = "The price of " + b.getTotalPrice() + " was agreed. ";
            if (role == StayCounterParty.OWNER) chatNotifications.postStayNotice(b, agreed + payNow(b), b.getGuest());
            else chatNotifications.postStayNotice(b, agreed + "The guest has until the deadline to send the downpayment to your GCash.", b.getProperty().getOwner());
            return;
        }
        chatNotifications.postStayNotice(b, "The price of " + b.getTotalPrice() + " was agreed and the stay is confirmed. On check-in day, the guest shows a check-in code from My stays.",
                role == StayCounterParty.OWNER ? b.getGuest() : b.getProperty().getOwner());
    }

    /** Both sides agreed: confirmed at once, or first the downpayment when the property asks for one. */
    private void accept(User by, StayBooking booking) {
        User host = booking.getProperty().getOwner();
        if (CurrentUser.paused(host) && !isOwner(booking, by)) throw new ResponseStatusException(HttpStatus.CONFLICT, "This property can't take bookings right now");
        CurrentUser.requireNotPaused(host);
        if (isOwner(booking, by)) openFees.requireNothingOwed(host.getId());
        else if (openFees.owed(host.getId()) > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "This property can't take bookings right now");
        booking.setDownpaymentAmount(StayDownpayment.amount(booking)); // a counter may have changed the total
        if (booking.getDownpaymentAmount() > 0) {
            booking.setStatus(StayStatus.AWAITING_PAYMENT);
            waitForPayment(booking);
        } else {
            booking.setStatus(StayStatus.CONFIRMED);
        }
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
    }

    private static void waitForPayment(StayBooking booking) {
        booking.setPaymentSubmittedAt(null);
        booking.setPaymentDeadline(StayDownpayment.deadline(booking));
        booking.setDownpaymentRound(booking.getDownpaymentRound() + 1);
    }

    private static String payNow(StayBooking b) {
        return "Send the " + StayDownpayment.pesos(b.getDownpaymentAmount())
                + " downpayment to the host's GCash within " + StayDownpayment.HOURS_TO_PAY + " hours to keep your dates.";
    }

    /** The guest paid the host's GCash. Can be sent again until the host answers, to fix a wrong number or picture. */
    @Transactional
    public void submitDownpayment(User guest, Long bookingId, String reference, String proofUrl) {
        StayBooking booking = locked(bookingId);
        if (!booking.getGuest().getId().equals(guest.getId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        requireAwaiting(booking);
        String ref = reference == null ? "" : reference.trim();
        if (ref.isEmpty() || ref.length() > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the GCash reference number");
        UploadUrl.requireUploadUrl(proofUrl, true);
        booking.setPaymentReference(ref);
        booking.setPaymentProofUrl(proofUrl);
        booking.setPaymentSubmittedAt(ManilaTime.now());
        booking.setDownpaymentRound(booking.getDownpaymentRound() + 1);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, fullName(guest) + " says they sent the "
                + StayDownpayment.pesos(booking.getDownpaymentAmount()) + " downpayment. Check your GCash, then answer in the app.",
                booking.getProperty().getOwner());
    }

    @Transactional
    public void downpaymentReceived(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireSentDownpayment(booking, owner, "Confirmed the downpayment of");
        booking.setPaymentConfirmedAt(ManilaTime.now());
        booking.setStatus(StayStatus.CONFIRMED);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, "The host got your downpayment and your stay is confirmed. On check-in day, open My stays and show your check-in code.",
                booking.getGuest());
    }

    @Transactional
    public void downpaymentNotReceived(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireSentDownpayment(booking, owner, "Said the downpayment did not arrive for");
        booking.setDownpaymentRefusedCount(booking.getDownpaymentRefusedCount() + 1);
        if (booking.getDownpaymentRefusedCount() > 1) {
            booking.setPaymentSubmittedAt(null); // refused, so nothing is due back by itself: an admin gets the report with both references
            cancelBooking(booking, null, "The downpayment couldn't be verified", false);
            chatNotifications.postStayNotice(booking, "Stay cancelled because the downpayment couldn't be verified." + StayDownpayment.DENIED_NOTE, null);
            return;
        }
        booking.setFirstPaymentReference(booking.getPaymentReference());
        booking.setFirstPaymentProofUrl(booking.getPaymentProofUrl());
        waitForPayment(booking);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, "The host did not find your downpayment. Check your GCash receipt and send the right reference number and screenshot within "
                + StayDownpayment.HOURS_TO_PAY + " hours.", booking.getGuest());
    }

    private static void requireAwaiting(StayBooking booking) {
        if (booking.getStatus() != StayStatus.AWAITING_PAYMENT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This stay is not waiting for a downpayment");
        }
    }

    private void requireSentDownpayment(StayBooking booking, User owner, String action) {
        requireHost(booking, owner, true, action);
        requireAwaiting(booking);
        if (booking.getPaymentSubmittedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The guest has not sent the downpayment yet");
        }
    }

    private static boolean accepted(StayBooking booking) {
        return booking.getStatus() == StayStatus.CONFIRMED || booking.getStatus() == StayStatus.AWAITING_PAYMENT;
    }

    private static String refundNote(StayBooking b, boolean toHost) {
        if (b.getDownpaymentRefund() == null) return StayDownpayment.denied(b) ? StayDownpayment.DENIED_NOTE : "";
        if (b.getDownpaymentRefund() <= 0) return toHost ? " You keep the downpayment." : "";
        String amount = StayDownpayment.pesos(b.getDownpaymentRefund());
        return toHost ? " Please return their " + amount + " downpayment by GCash." : " The host must return your " + amount + " downpayment.";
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
        requireHost(booking, owner, false, "Declined");
        requirePending(booking, "Only a pending request can be declined");
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reason is required");
        }
        cancelBooking(booking, booking.getProperty().getOwner(), reason.trim(), false);
        chatNotifications.postStayNotice(booking, "The property declined your request: " + reason.trim(),
                booking.getGuest());
    }

    @Transactional
    public void checkIn(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireHost(booking, owner, false, "Checked in");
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
        requireHost(booking, owner, false, "Completed");
        if (booking.getStatus() == StayStatus.COMPLETED) return; // idempotent: a repeated press is not an error
        if (booking.getStatus() != StayStatus.CHECKED_IN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a checked-in stay can be completed");
        }
        if (ManilaTime.today().isBefore(booking.getCheckOut())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The check-out date has not arrived");
        }
        completionStep.finish(booking);
    }

    /** The host must be there from this moment on. */
    static LocalDateTime checkInOpens(StayBooking b) {
        return b.getCheckIn().atTime(b.opensAt());
    }

    /** Six hours after the check-in time, so a guest who is only late keeps the room and the downpayment. */
    static LocalDateTime noShowFrom(StayBooking b) {
        return checkInOpens(b).plusHours(NO_SHOW_HOURS);
    }

    @Transactional
    public void noShow(User owner, Long bookingId) {
        StayBooking booking = locked(bookingId);
        requireHost(booking, owner, false, "Marked as no-show:");
        if (booking.getStatus() != StayStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a confirmed stay can be marked as a no-show");
        }
        LocalDateTime from = noShowFrom(booking);
        if (ManilaTime.now().isBefore(from)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can mark a no-show from " + NO_SHOW_TIME.format(from) + ". The guest may still be on the way.");
        }
        markNoShow(booking);
    }

    private static boolean over(StayBooking b) { return !ManilaTime.today().isBefore(b.getCheckOut()); }

    private void markNoShow(StayBooking booking) {
        booking.setStatus(StayStatus.NO_SHOW);
        booking.setDownpaymentRefund(StayDownpayment.refund(booking, true));
        booking.setUpdatedAt(ManilaTime.now());
        booking.setSaidNoGuestAt(ManilaTime.now());
        bookingRepo.saveAndFlush(booking);
        chatNotifications.postStayNotice(booking, "The property marked this stay as a no-show. If you were there, open your stays and tap I was there.", booking.getGuest());
        Long hostId = booking.getProperty().getOwner().getId(), guestId = booking.getGuest().getId();
        LocalDateTime since = ManilaTime.now().minusDays(REPEAT_DAYS);
        alertRepeat(hostId, bookingRepo.countSaidNoGuest(hostId, since), "Check this host", "said %d times in 30 days that a guest never came.", "no-guest:", booking);
        alertRepeat(guestId, bookingRepo.countGuestNoShows(guestId, since), "Check this guest", "was marked as a no-show %d times in 30 days.", "guest-no-show:", booking);
    }

    /** The host ended a stay they had accepted. */
    private void hostBroke(StayBooking booking) {
        booking.setHostCancelledAt(ManilaTime.now());
        bookingRepo.saveAndFlush(booking);
        Long hostId = booking.getProperty().getOwner().getId();
        alertRepeat(hostId, bookingRepo.countHostCancelled(hostId, ManilaTime.now().minusDays(REPEAT_DAYS)), "Check this host",
                "cancelled accepted stays or was not there %d times in 30 days.", "host-cancelled:", booking);
    }

    private void alertRepeat(Long userId, long times, String title, String what, String key, StayBooking booking) {
        if (times < REPEAT_ALERT) return;
        publisher.publishEvent(new AdminAlerts.Alert(userId, title, String.format(what, times), "/admin?tab=users", key + userId + ":" + booking.getId()));
    }

    private static final int REPEAT_ALERT = 3, REPEAT_DAYS = 30;

    /** The host answers "Did your guest stay?" after a check-out without a used code. */
    @Transactional
    public void answerStayed(User owner, Long bookingId, boolean stayed) {
        StayBooking booking = locked(bookingId);
        requireHost(booking, owner, false, stayed ? "Said the guest stayed:" : "Marked as no-show:");
        if (stayed && booking.getStatus() == StayStatus.COMPLETED) return;
        if (booking.getStatus() != StayStatus.CONFIRMED || !over(booking)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "There is nothing to answer for this stay");
        }
        if (!stayed) {
            markNoShow(booking);
            return;
        }
        completionStep.finish(booking);
        chatNotifications.postStayNotice(booking, "The host said you stayed, so your stay is completed. You can leave a review.", booking.getGuest());
    }

    /** From the day after the check-in day the guest may have been there, even without a used code. */
    static boolean started(StayBooking b) {
        return b.getStatus() == StayStatus.CHECKED_IN || (b.getStatus() == StayStatus.CONFIRMED && b.getCheckIn().isBefore(ManilaTime.today()));
    }

    @Transactional
    public void stopForSuspension(Long bookingId, Long suspendedId) {
        StayBooking booking = locked(bookingId);
        if (started(booking)) {
            if (booking.getFlaggedAt() == null) booking.flag(StayBooking.SUSPENDED);
            bookingRepo.save(booking);
            return;
        }
        if (booking.getStatus() != StayStatus.PENDING && !accepted(booking)) return;
        cancelBooking(booking, null, SuspensionService.WHY, false);
        boolean hostSuspended = booking.getProperty().getOwner().getId().equals(suspendedId);
        chatNotifications.postStayNotice(booking, "Stay cancelled. " + SuspensionService.WHY + refundNote(booking, !hostSuspended),
                hostSuspended ? booking.getGuest() : booking.getProperty().getOwner());
    }

    /** What an admin answers on a marked stay. CHECKED only takes the mark away. */
    public enum Settle { CHECKED, STAYED, NOT_STAYED }

    @Transactional
    public void settle(Long bookingId, Settle answer) {
        StayBooking booking = locked(bookingId);
        if (booking.getFlaggedAt() == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "This stay was already checked");
        boolean refundDue = StayBooking.REFUND_DUE.equals(booking.getFlagReason());
        if (answer == Settle.CHECKED) {
            if (StayBooking.GUEST_SAYS_STAYED.equals(booking.getFlagReason())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Choose if the guest stayed or not");
            booking.setFlaggedAt(null);
            bookingRepo.save(booking);
            return;
        }
        if (refundDue) throw new ResponseStatusException(HttpStatus.CONFLICT, "This stay only waits for a refund check");
        booking.setFlaggedAt(null);
        if (answer == Settle.STAYED) {
            booking.setDownpaymentRefund(null);
            completionStep.finish(booking);
            chatNotifications.postStayNotice(booking, "Admin checked stay #" + bookingId + " and closed it as completed.", null);
            return;
        }
        if (booking.getStatus() != StayStatus.NO_SHOW) {
            booking.setStatus(StayStatus.NO_SHOW);
            booking.setDownpaymentRefund(StayDownpayment.refund(booking, true));
        }
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postAdminSettledStay(booking, "Admin checked stay #" + bookingId + ". It stays closed as a no-show.");
    }

    /** The host marked a no-show but the guest says they came. Only an admin can tell who is right, so nothing moves by itself. */
    @Transactional
    public void disputeNoShow(User guest, Long bookingId) {
        StayBooking booking = locked(bookingId);
        if (!booking.getGuest().getId().equals(guest.getId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (booking.getStatus() != StayStatus.NO_SHOW) throw new ResponseStatusException(HttpStatus.CONFLICT, "This stay was not marked as a no-show");
        if (booking.getNoShowDisputedAt() != null) return;
        booking.setNoShowDisputedAt(ManilaTime.now());
        booking.flag(StayBooking.GUEST_SAYS_STAYED);
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, "The guest says they were there. Admin was told and will contact you both.", booking.getProperty().getOwner());
    }

    /** Only someone at the property can say that nobody is there. An app from before this sends no body: the admin sees that. */
    private static String whereTheGuestIs(com.wegotcha.backend.dto.PinDTO pin, com.wegotcha.backend.dto.PinDTO at) {
        if (pin == null) return "The property has no pin.";
        if (at == null) return "The guest's app sent no location.";
        GeoUtil.requireValidPin(at.getLat(), at.getLng(), true);
        long meters = Math.round(GeoUtil.haversineKm(pin.getLat(), pin.getLng(), at.getLat(), at.getLng()) * 1000);
        if (meters > AT_PROPERTY_METERS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You are not at the property yet. Go to its pin, then report this.");
        }
        return "The guest was " + meters + " m from the pin.";
    }

    /** The guest arrived and no host was there: the stay ends, the rooms free up and an admin gets the report. */
    @Transactional
    public void hostNoShow(User guest, Long bookingId, com.wegotcha.backend.dto.PinDTO at) {
        StayBooking booking = locked(bookingId);
        if (!booking.getGuest().getId().equals(guest.getId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        // A guest whose downpayment the host never answered is just as stuck, and has no code to show.
        boolean unanswered = booking.getStatus() == StayStatus.AWAITING_PAYMENT && booking.getPaymentSubmittedAt() != null;
        if (booking.getStatus() != StayStatus.CONFIRMED && !unanswered) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can only report a missing host before check-in");
        }
        LocalDateTime opens = checkInOpens(booking);
        if (ManilaTime.now().isBefore(opens)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can report this from the check-in time, " + NO_SHOW_TIME.format(opens) + ".");
        }
        Property property = booking.getProperty();
        String place = whereTheGuestIs(booking.pin(), at);
        cancelBooking(booking, guest, "The guest says the host was not there", false);
        hostBroke(booking);
        reportRepo.save(StayAutoCompleteStep.hostReport(booking, "Guest says the host was not there for stay #" + booking.getId() + ". " + place));
        chatNotifications.postStayNotice(booking, "The guest reported that the host was not there. The stay is closed and admin was told." + refundNote(booking, true),
                property.getOwner());
    }

    /** Closes stays nobody closed 3 days after checkout, one transaction per stay. Returns how many it completed. */
    @Scheduled(fixedRate = 3_600_000)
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

    /** Asks only in the daytime, like the gig questions. */
    @Scheduled(fixedRate = 3_600_000)
    public void askHostsDue() { askHosts(ManilaTime.now()); }

    void askHosts(LocalDateTime now) {
        if (now.getHour() < 7 || now.getHour() >= 21) return;
        for (Long id : bookingRepo.findToAskHostIds(now.toLocalDate(), now.minusDays(1))) {
            try {
                completionStep.askHost(id, now);
            } catch (RuntimeException e) {
                log.error("Asking the host of stay #{} failed; continuing with the rest", id, e);
            }
        }
    }

    /** Cancels pending requests nobody answered within 24 hours, or for today within 2 hours. Returns how many it expired. */
    @Scheduled(fixedRate = 3_600_000)
    public int expirePendingDue() {
        int expired = 0;
        for (Long id : bookingRepo.findExpiredPendingIds(ManilaTime.now().minusHours(24), sameDayCutoff(ManilaTime.now()), ManilaTime.today())) {
            try {
                if (completionStep.expirePending(id)) expired++;
            } catch (RuntimeException e) {
                log.error("Expiry of stay request #{} failed; continuing with the rest", id, e);
            }
        }
        return expired;
    }

    /** A host gets 2 hours to answer a request for today, and never has to answer before 10 in the morning. */
    static LocalDateTime sameDayCutoff(LocalDateTime now) {
        return now.minusHours(now.getHour() < 10 ? 24 : 2);
    }

    /** Frees dates whose downpayment never came, and closes stays where the host never answered a sent one. */
    @Scheduled(fixedRate = 3_600_000)
    public int closeUnpaidDue() {
        int closed = 0;
        for (Long id : bookingRepo.findUnpaidDueIds(ManilaTime.now(), ManilaTime.today())) {
            try {
                if (completionStep.closeUnpaid(id)) closed++;
            } catch (RuntimeException e) {
                log.error("Closing unpaid stay #{} failed; continuing with the rest", id, e);
            }
        }
        return closed;
    }

    /** Admin moderation: cancels the still-upcoming confirmed stays of a property. Checked-in stays stay as they are. */
    @Transactional
    public int cancelFutureForProperty(Property property, String reason) {
        List<StayBooking> future = bookingRepo.findFutureConfirmedByPropertyId(property.getId(), ManilaTime.today());
        for (StayBooking booking : future) {
            cancelBooking(booking, null, reason, false);
            chatNotifications.postStayNotice(booking, "The property cancelled your stay: " + reason + refundNote(booking, false), booking.getGuest());
        }
        return future.size();
    }

    private void cancelBooking(StayBooking booking, User cancelledBy, String reason, boolean hostKeepsDownpayment) {
        booking.setDownpaymentRefund(StayDownpayment.refund(booking, hostKeepsDownpayment));
        booking.setStatus(StayStatus.CANCELLED);
        booking.setCancelledBy(cancelledBy);
        booking.setCancelledAt(ManilaTime.now());
        booking.setCancelReason(reason);
        booking.setCounterTotal(null);
        booking.setCounterParty(null);
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        StayAutoCompleteStep.reportDenied(booking, reportRepo);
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

    private static boolean isOwner(StayBooking booking, User user) {
        return booking.getProperty().getOwner().getId().equals(user.getId());
    }

    /** The owner, or staff of this property. What staff did is recorded, and rolled back if the action is refused. */
    private void requireHost(StayBooking booking, User user, boolean payment, String action) {
        Property p = booking.getProperty();
        if (staff.actFor(user, BusinessKind.PROPERTY, p.getId(), p.getOwner(), payment, booking.getGuest()) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the property owner can do this");
        }
        if (action.equals("Completed") && booking.getStatus() == StayStatus.COMPLETED) return; // a repeated press
        staff.log(user, BusinessKind.PROPERTY, p.getId(), p.getOwner(), action + " stay #" + booking.getId());
    }

    private static String fullName(User user) {
        return ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
    }
}
