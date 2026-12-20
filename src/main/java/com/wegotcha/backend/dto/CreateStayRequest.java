package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/** Ranges (dates, quantity, guests) are checked in StayBookingService so every caller gets them. */
@Getter
@Setter
public class CreateStayRequest {
    @NotNull private Long roomTypeId;
    @NotNull private LocalDate checkIn;
    @NotNull private LocalDate checkOut;
    @NotNull private Integer quantity;
    @NotNull private Integer guests;
    @NotNull private PaymentMethod paymentMethod;
    /** null = false. */
    private Boolean negotiable;
}
