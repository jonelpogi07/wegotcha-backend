package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.TopupStatus;
import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;

@Value
@Builder
public class TopupRequestDTO {
    Long id;
    Long userId;
    Integer gigcoinsAmount;
    Integer amountPhp;
    String paymentMethod;
    String referenceNumber;
    String proofUrl;
    TopupStatus status;
    String adminNote;
    LocalDateTime createdAt;
    LocalDateTime reviewedAt;
}
