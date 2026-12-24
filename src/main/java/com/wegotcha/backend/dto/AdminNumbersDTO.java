package com.wegotcha.backend.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Totals only, no names. {@code days} holds just the days with something in them, and the website adds them up,
 * so a total can never disagree with its chart.
 */
public record AdminNumbersDTO(LocalDate from, LocalDate to, LocalDate countFrom, List<Day> days,
                              long totalUsers, long peopleWhoUsedIt, long endedWithoutCompleting,
                              Partners partners, Double averageRating, long ratingCount, List<Area> areas) {
    public record Day(LocalDate day, long newUsers, long gigs, long services, long orders, long stays,
                      double value, long deliveryFees, long feesGc, long moneyPhp) {}

    public record Partners(long stores, long services, long properties, long riders) {}

    public record Area(String barangay, String city, long users, long completed) {}
}
