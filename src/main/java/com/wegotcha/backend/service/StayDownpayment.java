package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.StayBooking;

import java.time.LocalDateTime;
import java.util.Set;

/** The rules for the part of a stay paid up front, straight to the host's GCash. */
public final class StayDownpayment {
    public static final Set<Integer> PERCENTS = Set.of(0, 20, 30, 50);
    static final int HOURS_TO_PAY = 24;
    /** A guest who cancels at least this many days before check-in gets all of it back. */
    static final int REFUND_DAYS = 3;

    private StayDownpayment() {}

    /** Whole pesos of everything the guest pays, service fee included. */
    public static double amount(StayBooking b) {
        double total = (b.getTotalPrice() == null ? 0 : b.getTotalPrice()) + (b.getServiceFee() == null ? 0 : b.getServiceFee());
        return Math.round(total * b.getDownpaymentPercent() / 100.0);
    }

    static LocalDateTime deadline(StayBooking b) {
        LocalDateTime full = ManilaTime.now().plusHours(HOURS_TO_PAY);
        LocalDateTime checkInDayEnds = b.getCheckIn().atTime(23, 59);
        return full.isBefore(checkInDayEnds) ? full : checkInDayEnds;
    }

    /** What the host must return; null when no payment was sent. Until the host confirms it there was no stay to lose, so it all goes back. */
    static Double refund(StayBooking b, boolean hostKeepsIt) {
        if (b.getPaymentSubmittedAt() == null && b.getPaymentConfirmedAt() == null) return null;
        return hostKeepsIt && b.getPaymentConfirmedAt() != null ? 0.0 : b.getDownpaymentAmount();
    }

    /** The guest sent proof but the host said it never arrived. Nobody knows who is right, so an admin has to look. */
    static boolean denied(StayBooking b) {
        return b.getPaymentReference() != null && b.getPaymentSubmittedAt() == null && b.getPaymentConfirmedAt() == null;
    }

    static final String DENIED_NOTE = " The host did not find the downpayment the guest sent, so admin was told. Guest: keep your GCash receipt.";

    static boolean guestCancelsLate(StayBooking b) {
        return ManilaTime.today().isAfter(b.getCheckIn().minusDays(REFUND_DAYS));
    }

    static String pesos(double amount) {
        return "₱" + String.format("%,.0f", amount);
    }
}
