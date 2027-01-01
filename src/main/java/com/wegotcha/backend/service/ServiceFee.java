package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;

/** One rule for the platform service fee: ceil to a whole peso / GigCoin, 10% when unset. */
public final class ServiceFee {
    private ServiceFee() {}

    public static int percent(Integer percent) {
        return percent == null ? 10 : percent;
    }

    /** The worker's fee for a gig: the saved one, or for an open gig today's percent. Hired before the percent existed: the old flat fee. */
    public static int gigster(JobPost j, SystemSettings s) {
        if (j.getGigsterFee() != null && j.getHoursWorked() != null && j.getAmount() != null) {
            return amount(j.getAmount() * j.getHoursWorked(), j.getGigsterFeePercent() != null ? j.getGigsterFeePercent() : s.getGigsterFeePercent());
        }
        if (j.getGigsterFee() != null) return j.getGigsterFee();
        return j.getStatus() == JobStatus.OPEN ? amount(j.getAmount() == null ? 0 : j.getAmount(), s.getGigsterFeePercent()) : s.getGigsterBookingFee();
    }

    /** What the client paid to post this gig or booking, and so what they get back when nobody takes it. */
    public static int postCost(JobPost j, SystemSettingsService settings) {
        if (j.getGigPostCost() != null) return j.getGigPostCost();
        return j.getSourceType() == GigSourceType.SERVICE ? settings.getStandardGigPostCost() : 0;
    }

    /** What goes back to the client when an open gig is closed: the posting cost, unless someone applied. A service booking counts as unanswered until accepted. */
    public static int postRefund(JobPost j, java.util.function.BooleanSupplier hasApplicants, SystemSettingsService settings) {
        boolean directService = j.getSourceType() == GigSourceType.SERVICE && j.getTargetProviderId() != null;
        return j.getStatus() == JobStatus.OPEN && (directService || !hasApplicants.getAsBoolean()) ? postCost(j, settings) : 0;
    }

    public static int amount(double base, Integer percent) {
        if (base <= 0) return 0;
        return (int) Math.ceil(base * percent(percent) / 100.0);
    }
}
