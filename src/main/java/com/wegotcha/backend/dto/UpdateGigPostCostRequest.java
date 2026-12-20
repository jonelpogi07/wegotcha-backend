package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class UpdateGigPostCostRequest {
    /** Per-partner gig post cost; null clears the override and falls back to the standard gig post cost. */
    @Min(0) @Max(100)
    private Integer gigPostCost;
}