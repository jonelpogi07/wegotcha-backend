package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.StayBookingRepository;
import com.wegotcha.backend.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Completion of a stay: the shared finish/charge logic plus the per-booking scheduler step.
 * A separate bean so the step's REQUIRES_NEW goes through the Spring proxy and one bad booking cannot abort the batch.
 */
@Service
@RequiredArgsConstructor
public class StayAutoCompleteStep {

    private final StayBookingRepository bookingRepo;
    private final UserRepository userRepo;
    private final GigCoinLedgerService gigCoinLedgerService;
    private final ChatNotificationService chatNotifications;
    private final EntityManager entityManager;
    private final com.wegotcha.backend.repository.ReportRepository reportRepo;

    /** Locks the booking first, skips it unless still open, completes and charges. Returns true if it completed it. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean autoComplete(Long bookingId, int daysAfterCheckout) {
        StayBooking booking = bookingRepo.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null || booking.getStatus() != StayStatus.CHECKED_IN || booking.getFlaggedAt() != null) return false;
        finish(booking);
        chatNotifications.postStayNotice(booking, "Stay completed automatically " + daysAfterCheckout
                + " days after check-out.", null);
        return true;
    }

    static final int ASKS = 3;

    /** The guest's code was never used: the host is asked on three days, and silence after the last one counts as yes. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void askHost(Long bookingId, java.time.LocalDateTime now) {
        StayBooking booking = bookingRepo.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null || booking.getStatus() != StayStatus.CONFIRMED || booking.getFlaggedAt() != null) return;
        if (booking.getCheckInAskedAt() != null && booking.getCheckInAskedAt().isAfter(now.minusDays(1))) return;
        if (booking.getCheckInAsks() >= ASKS) {
            finish(booking);
            chatNotifications.postStayNotice(booking, "Stay #" + bookingId + " counts as completed because the host did not say that the guest never came.", null);
            return;
        }
        booking.setCheckInAsks(booking.getCheckInAsks() + 1);
        booking.setCheckInAskedAt(now);
        bookingRepo.save(booking);
        chatNotifications.postDidGuestStay(booking, fee(booking), booking.getCheckInAsks() == ASKS);
    }

    /** Cancels a pending request nobody answered yet. Returns false if it is no longer pending. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expirePending(Long bookingId) {
        StayBooking booking = bookingRepo.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null || booking.getStatus() != StayStatus.PENDING) return false;
        booking.setStatus(StayStatus.CANCELLED);
        booking.setCancelledBy(null);
        booking.setCancelReason("Host did not respond in time");
        booking.setCounterTotal(null);
        booking.setCounterParty(null);
        booking.setCancelledAt(ManilaTime.now());
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking,
                "Your stay request expired because the host did not respond in time. The rooms are free again.",
                booking.getGuest());
        return true;
    }

    /** Rechecks under the lock, because the guest may have paid or the host answered since the list was made. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean closeUnpaid(Long bookingId) {
        StayBooking booking = bookingRepo.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null || booking.getStatus() != StayStatus.AWAITING_PAYMENT) return false;
        boolean sent = booking.getPaymentSubmittedAt() != null;
        boolean due = sent ? booking.getCheckIn().isBefore(ManilaTime.today()) : booking.getPaymentDeadline().isBefore(ManilaTime.now());
        if (!due) return false;
        booking.setStatus(StayStatus.CANCELLED);
        booking.setCancelledBy(null);
        booking.setCancelReason(sent ? "The host did not confirm the downpayment" : "The downpayment was not received in time");
        booking.setDownpaymentRefund(StayDownpayment.refund(booking, false));
        booking.setCancelledAt(ManilaTime.now());
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        if (sent) {
            reportRepo.save(hostReport(booking, "Closed by the system: the host never answered the downpayment sent for stay #" + booking.getId()));
            chatNotifications.postStayNotice(booking, "Stay closed because the host did not confirm the downpayment. The host must return "
                    + StayDownpayment.pesos(booking.getDownpaymentRefund()) + " and admin was told.", null);
        } else {
            boolean denied = reportDenied(booking, reportRepo);
            chatNotifications.postStayNotice(booking, "Stay cancelled because the downpayment was not received in time. The dates are free again."
                    + (denied ? StayDownpayment.DENIED_NOTE : ""), null);
        }
        return true;
    }

    /** Called when a stay closes: a payment the host denied goes to an admin, who sees the reference and screenshot. */
    static boolean reportDenied(StayBooking booking, com.wegotcha.backend.repository.ReportRepository reports) {
        if (!StayDownpayment.denied(booking)) return false;
        reports.save(hostReport(booking, "Stay #" + booking.getId() + ": the guest sent proof of the " + StayDownpayment.pesos(booking.getDownpaymentAmount())
                + " downpayment (GCash reference " + booking.getPaymentReference()
                + (booking.getFirstPaymentReference() == null || booking.getFirstPaymentReference().equals(booking.getPaymentReference()) ? "" : ", first sent as " + booking.getFirstPaymentReference())
                + "), but the host said it did not arrive."));
        return true;
    }

    static Report hostReport(StayBooking booking, String note) {
        Property property = booking.getProperty();
        return Report.builder().reporter(booking.getGuest()).targetUser(property.getOwner())
                .type(ReportType.LISTING_REPORT).targetKind("PROPERTY").targetId(property.getId())
                .reason("OTHER").note(note).status(ReportStatus.PENDING).reportedAt(ManilaTime.now()).build();
    }

    /** Moves a locked stay to COMPLETED and charges the owner once, inside the caller's transaction. */
    void finish(StayBooking booking) {
        if (booking.getStatus() == StayStatus.COMPLETED) return; // idempotent: never charge twice
        booking.setStatus(StayStatus.COMPLETED);
        booking.setCompletedAt(ManilaTime.now());
        booking.setUpdatedAt(ManilaTime.now());
        bookingRepo.save(booking);
        chargeCompletion(booking);
    }

    private static int fee(StayBooking booking) {
        int percent = ServiceFee.percent(booking.getProperty().getCompletionFeePercent());
        double savedFee = booking.getServiceFee() == null ? 0 : booking.getServiceFee();
        return savedFee > 0
            ? (int) savedFee
            : (booking.getTotalPrice() == null ? 0 : ServiceFee.amount(booking.getTotalPrice(), percent));
    }

    private void chargeCompletion(StayBooking booking) {
        int fee = fee(booking);
        if (fee <= 0) return;
        User owner = userRepo.findByIdForUpdate(booking.getProperty().getOwner().getId()).orElse(null);
        if (owner == null) return;
        // open-in-view may have handed back a stale managed owner; re-read the committed row under the lock.
        entityManager.refresh(owner, LockModeType.PESSIMISTIC_WRITE);
        gigCoinLedgerService.chargeFee(owner, fee, TransactionType.COMPLETION_DEDUCTION_STAY,
                "Service fee for stay #" + booking.getId() + " (" + booking.getProperty().getName() + ")", null, "/top-up");
    }
}
