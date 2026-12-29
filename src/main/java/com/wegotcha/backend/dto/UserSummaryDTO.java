package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.GigsterRateType;
import lombok.*;

import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserSummaryDTO {
    private Long id;
    private String fullName;
    private String avatarUrl;
    private String barangay;
    private String city;
    private Boolean phoneVerified;
    /** True or false only; the ID itself is never sent. */
    private Boolean idVerified;
    private Double ratingAverage;
    private Integer ratingCount;
    private Integer completedGigs;
    private Boolean isNegotiable;
    private List<String> availableDays;
    private GigsterRateType rateType;
    /** See Presence.minutesAgo. Only filled in chats, on gig posts and for applicants. */
    private Integer activeMinutesAgo;
}