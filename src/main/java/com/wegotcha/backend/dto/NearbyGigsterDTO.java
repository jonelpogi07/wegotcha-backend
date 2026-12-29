package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class NearbyGigsterDTO {
    private Long id;
    private String fullName;
    private String avatarUrl;
    private String bio;
    private String barangay;
    private String city;
    /** Whole km between the two home pins, measured to a coarse grid square. */
    private Double distanceKm;
    private Double ratingAverage;
    private Integer ratingCount;
    private Integer completedGigs;
    private Boolean phoneVerified;
    /** True or false only; the ID itself is never sent. */
    private Boolean idVerified;
    private java.util.List<String> skills;
    private java.util.List<String> availableDays;
    private com.wegotcha.backend.domain.GigsterRateType rateType;
    private Boolean isNegotiable;
    /** See Presence.minutesAgo. */
    private Integer activeMinutesAgo;
    private java.util.List<GigsterServiceDTO> services;
}
