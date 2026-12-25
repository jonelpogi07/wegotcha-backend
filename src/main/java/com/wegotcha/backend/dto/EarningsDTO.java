package com.wegotcha.backend.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** What an earner made, per kind of work. Money is what customers agreed to pay them directly, not proof that it arrived. */
public record EarningsDTO(LocalDate from, LocalDate to, boolean compared, List<Kind> kinds) {
    /** kept = paid - fees; one GigCoin is one peso. previousKept covers the same number of days just before. */
    public record Kind(String kind, long jobs, double paid, double fees, double kept, long notDone, double toReturn, double previousKept) {}

    /** One finished or cancelled piece of work. */
    public record Entry(String kind, long id, String title, String person, LocalDateTime at,
                        double paid, double fee, double refund, String state, boolean hourly) {}

    /** One open piece of work. No day means now or as soon as possible. */
    public record Event(String kind, long id, String event, boolean needsAnswer, LocalDate day, LocalTime time,
                        String title, String person, String detail, double amount, double prepaid) {}
}
