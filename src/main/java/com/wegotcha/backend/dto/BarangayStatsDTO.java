package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class BarangayStatsDTO {
    private String barangay;
    private String city;
    private Long userCount;
    private Long gigCount;
    private Long completedGigCount;
}