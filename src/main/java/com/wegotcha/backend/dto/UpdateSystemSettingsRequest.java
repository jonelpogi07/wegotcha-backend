package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class UpdateSystemSettingsRequest {
    @Min(0) @Max(1000)
    private Integer newAccountFreeGigCoins;
    @Min(1) @Max(1000)
    private Integer gcashGigCoinsPerPhp;
    @Min(0) @Max(100)
    private Integer standardGigPostCost;
    @Min(0) @Max(1000)
    private Integer standardScreeningUnlockCost;
    @Min(1) @Max(1000000)
    private Integer minGigRate;
    private Boolean merchantsEnabled;
    private Boolean servicesEnabled;
    private Boolean propertiesEnabled;
    @Min(1) @Max(10000)
    private Integer riderBaseFee;
    @jakarta.validation.constraints.DecimalMin("0") @jakarta.validation.constraints.DecimalMax("50")
    private Double riderBaseKm;
    @Min(0) @Max(1000)
    private Integer riderFeePerTenthKm;
    @jakarta.validation.constraints.DecimalMin("1") @jakarta.validation.constraints.DecimalMax("100")
    private Double riderMaxKm;
    @Min(0) @Max(100)
    private Integer codUnlockOrders;
    @Min(0) @Max(1000000)
    private Integer codMaxOrderTotal;
    @Min(1) @Max(1440)
    private Integer merchantResponseMinutes;
    @Min(1) @Max(1440)
    private Integer paymentWindowMinutes;
    @Min(1) @Max(1440)
    private Integer riderSearchMinutes;
    @jakarta.validation.constraints.DecimalMin("1") @jakarta.validation.constraints.DecimalMax("50")
    private Double riderDispatchRadiusKm;
    @Min(0) @Max(60)
    private Integer riderDispatchExclusiveMinutes;
    @Min(1) @Max(20)
    private Integer riderMaxActiveOrders;
    @Min(1) @Max(1440)
    private Integer riderConfirmMinutes;
    @Min(1) @Max(168)
    private Integer riderStaleHours;
    private Boolean ridersEnabled;
    private Boolean riderNearRequired;
    @Min(0) @Max(50)
    private Integer gigsterFeePercent;
    @Min(0) @Max(1000)
    private Integer inviteInviterCoins;
    @Min(0) @Max(1000)
    private Integer inviteFriendCoins;
    @Min(0) @Max(1000)
    private Integer maxWaitingOrders;
    @Min(0) @Max(1000)
    private Integer maxWaitingStays;
    @Min(0) @Max(1000)
    private Integer maxWaitingBookings;
    @Min(0) @Max(1000)
    private Integer maxActiveGigs;
    @Min(0) @Max(1000)
    private Integer gigPhotosPerDay;
    @Min(0) @Max(1000)
    private Integer profilePhotosPerDay;
    @Min(0) @Max(1000)
    private Integer reviewPhotosPerDay;
    @jakarta.validation.constraints.Size(max = 1000)
    private String gcashQrUrl;
    @jakarta.validation.constraints.Size(max = 1000)
    private String displayQrUrl;
    @jakarta.validation.constraints.Size(max = 200)
    private String gcashAccountName;
    @jakarta.validation.constraints.Size(max = 30)
    private String gcashMobileNumber;
    /** YYYY-MM-DD. Empty clears it; null leaves it alone. */
    private String countFrom;
}
