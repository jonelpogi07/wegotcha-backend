package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class UpdateCompletionDeductionRequest {
    @Min(0) @Max(1000)
    private Integer completionGigCoinsDeduction;
    /** Percent commission: merchant item total, service job amount, or final stay total. */
    @Min(0) @Max(100)
    private Integer completionFeePercent;
}
