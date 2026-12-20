package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AdjustGigCoinsRequest {
    private Integer amount;
    private String reason;
}