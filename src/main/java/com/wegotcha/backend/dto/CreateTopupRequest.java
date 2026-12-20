package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class CreateTopupRequest {
    /** Display only: the server derives the credited amount from amountPhp. */
    @Min(0)
    private Integer gigcoinsAmount;
    @NotNull
    @Min(1)
    @jakarta.validation.constraints.Max(100000)
    private Integer amountPhp;
    @NotBlank
    @Size(max = 100)
    private String referenceNumber;
    @Size(max = 1000)
    private String proofUrl;
}
