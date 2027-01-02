package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;

@Value
@Builder
public class SystemSettingsDTO {
    int newAccountFreeGigCoins;
    int gcashGigCoinsPerPhp;
    int standardGigPostCost;
    int standardScreeningUnlockCost;
    int minGigRate;
    boolean merchantsEnabled;
    boolean servicesEnabled;
    boolean propertiesEnabled;
    int riderBaseFee;
    double riderBaseKm;
    int riderFeePerTenthKm;
    double riderMaxKm;
    int codUnlockOrders;
    int codMaxOrderTotal;
    int merchantResponseMinutes;
    int paymentWindowMinutes;
    int riderSearchMinutes;
    double riderDispatchRadiusKm;
    int riderDispatchExclusiveMinutes;
    int riderMaxActiveOrders;
    int riderConfirmMinutes;
    int riderStaleHours;
    boolean ridersEnabled;
    boolean riderNearRequired;
    /** Always 0: older apps showed the flat fee, which is now a percent. */
    int gigsterBookingFee;
    int gigsterFeePercent;
    int inviteInviterCoins;
    int inviteFriendCoins;
    int maxWaitingOrders;
    int maxWaitingStays;
    int maxWaitingBookings;
    int maxActiveGigs;
    int gigPhotosPerDay;
    int profilePhotosPerDay;
    int reviewPhotosPerDay;
    String gcashQrUrl;
    String displayQrUrl;
    String gcashAccountName;
    String gcashMobileNumber;
    java.time.LocalDate countFrom;
    LocalDateTime updatedAt;
    String updatedBy;
}
