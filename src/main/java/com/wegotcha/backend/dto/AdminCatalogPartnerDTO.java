package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Builder
public class AdminCatalogPartnerDTO {
    private Long id;
    private Long ownerId;
    private String ownerName;
    private String ownerEmail;
    private String name;
    private List<String> categories;
    private String barangay;
    private String city;
    private Boolean isVerified;
    private Boolean isActive;
    private Boolean isAvailable;
    private Long catalogItemCount;
    private LocalDateTime createdAt;
    private List<AdminCatalogItemDTO> catalogItems;
    private Integer completionGigCoinsDeduction;
    private Integer completionFeePercent;
    private Integer gigCoinsBalance;
    private Integer gigPostCost;
    private Integer screeningUnlockCost;
    /** Properties only: how many upcoming stays the owner cancelled. */
    private Integer ownerCancellationCount;
}
