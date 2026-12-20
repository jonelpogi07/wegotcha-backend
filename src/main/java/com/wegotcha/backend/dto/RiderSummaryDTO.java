package com.wegotcha.backend.dto;

/** Earnings = delivery fees of DELIVERED orders only; cancelled = CANCELLED + EXPIRED + REJECTED_BY_MERCHANT. */
public record RiderSummaryDTO(double earnings, long delivered, double km, long cancelled) {}
