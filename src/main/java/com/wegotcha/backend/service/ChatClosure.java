package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;

import java.time.Duration;
import java.time.LocalDateTime;

/** When a chat's work ended; the conversation closes GRACE later. Report/appeal threads have no end, so never close. */
public final class ChatClosure {
    public static final Duration GRACE = Duration.ofHours(6);
    public static final String CLOSED_MESSAGE = "This conversation closed 6 hours after it ended.";

    private ChatClosure() {}

    /** The instant the thread closed, or null while it is still open (or has no end). */
    public static LocalDateTime closedAt(LocalDateTime endedAt, LocalDateTime now) {
        if (endedAt == null) return null;
        LocalDateTime at = endedAt.plus(GRACE);
        return now.isBefore(at) ? null : at;
    }

    /** Job COMPLETED/CANCELLED (its updatedAt), or this application REJECTED/CANCELLED (statusChangedAt); earliest wins. */
    public static LocalDateTime endedAt(Application a) {
        LocalDateTime fromJob = null, fromApp = null;
        JobPost j = a.getJob();
        if (j != null && (j.getStatus() == JobStatus.COMPLETED || j.getStatus() == JobStatus.CANCELLED)) {
            fromJob = j.getUpdatedAt();
        }
        if (a.getStatus() == ApplicationStatus.REJECTED || a.getStatus() == ApplicationStatus.CANCELLED) {
            fromApp = a.getStatusChangedAt() != null ? a.getStatusChangedAt() : a.getCreatedAt();
        }
        if (fromJob == null) return fromApp;
        return fromApp == null || fromJob.isBefore(fromApp) ? fromJob : fromApp;
    }

    /** While the host owes the guest money back, or denies getting it, both keep the chat a week longer to arrange it. */
    public static LocalDateTime endedAt(StayBooking b) {
        LocalDateTime ended = stayEndedAt(b);
        boolean money = b.getDownpaymentRefund() != null ? b.getDownpaymentRefund() > 0 : StayDownpayment.denied(b);
        return ended != null && money ? ended.plusDays(7) : ended;
    }

    private static LocalDateTime stayEndedAt(StayBooking b) {
        if (b.getStatus() == StayStatus.COMPLETED && b.getCompletedAt() != null) return b.getCompletedAt();
        if (b.getStatus() == StayStatus.CANCELLED && b.getCancelledAt() != null) return b.getCancelledAt();
        boolean ended = b.getStatus() == StayStatus.COMPLETED || b.getStatus() == StayStatus.CANCELLED
            || b.getStatus() == StayStatus.NO_SHOW;
        return ended ? b.getUpdatedAt() : null;
    }

    public static LocalDateTime endedAt(MerchantOrder o) {
        return switch (o.getStatus()) {
            case DELIVERED -> o.getDeliveredAt() != null ? o.getDeliveredAt() : o.getStatusChangedAt();
            case REJECTED_BY_MERCHANT, CANCELLED, EXPIRED ->
                o.getStatusChangedAt() != null ? o.getStatusChangedAt() : o.getUpdatedAt();
            default -> null;
        };
    }
}
