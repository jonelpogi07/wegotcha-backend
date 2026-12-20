package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class SubmitPaymentRequest {
    @NotBlank @Size(max = 100) private String referenceNumber;
    @NotBlank @Size(max = 1000) private String proofUrl;
}
