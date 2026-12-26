package com.wegotcha.backend.dto;

import jakarta.validation.constraints.*;

import java.time.LocalDate;

public record PromoCodeRequest(
    @NotNull @Pattern(regexp = "[A-Za-z0-9]{4,20}", message = "Use 4 to 20 letters and numbers, no spaces") String code,
    @NotNull @Min(1) @Max(1000) Integer coins,
    @NotNull @Min(1) @Max(100000) Integer maxUses,
    LocalDate lastDay) {}
