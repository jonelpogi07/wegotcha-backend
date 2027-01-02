package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.dto.SystemSettingsDTO;
import com.wegotcha.backend.service.SystemSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
public class SettingsController {
    private final SystemSettingsService settingsService;

    @GetMapping
    public SystemSettingsDTO get() {
        SystemSettings s = settingsService.getOrCreate();
        return SystemSettingsDTO.builder()
            .newAccountFreeGigCoins(s.getNewAccountFreeGigCoins())
            .gcashGigCoinsPerPhp(s.getGcashGigCoinsPerPhp())
            .standardGigPostCost(s.getStandardGigPostCost())
            .standardScreeningUnlockCost(0)
            .minGigRate(s.getMinGigRate())
            .merchantsEnabled(Boolean.TRUE.equals(s.getMerchantsEnabled()))
            .servicesEnabled(Boolean.TRUE.equals(s.getServicesEnabled()))
            .propertiesEnabled(Boolean.TRUE.equals(s.getPropertiesEnabled()))
            .riderBaseFee(s.getRiderBaseFee())
            .riderBaseKm(s.getRiderBaseKm())
            .riderFeePerTenthKm(s.getRiderFeePerTenthKm())
            .riderMaxKm(s.getRiderMaxKm())
            .codUnlockOrders(s.getCodUnlockOrders())
            .codMaxOrderTotal(s.getCodMaxOrderTotal())
            .merchantResponseMinutes(s.getMerchantResponseMinutes())
            .paymentWindowMinutes(s.getPaymentWindowMinutes())
            .riderSearchMinutes(s.getRiderSearchMinutes())
            .riderDispatchRadiusKm(s.getRiderDispatchRadiusKm())
            .riderDispatchExclusiveMinutes(s.getRiderDispatchExclusiveMinutes())
            .riderMaxActiveOrders(s.getRiderMaxActiveOrders())
            .riderConfirmMinutes(s.getRiderConfirmMinutes())
            .riderStaleHours(s.getRiderStaleHours())
            .ridersEnabled(Boolean.TRUE.equals(s.getRidersEnabled()))
            .riderNearRequired(Boolean.TRUE.equals(s.getRiderNearRequired()))
            .gigsterFeePercent(com.wegotcha.backend.service.ServiceFee.percent(s.getGigsterFeePercent()))
            .inviteInviterCoins(s.getInviteInviterCoins())
            .inviteFriendCoins(s.getInviteFriendCoins())
            .maxWaitingOrders(s.getMaxWaitingOrders())
            .maxWaitingStays(s.getMaxWaitingStays())
            .maxWaitingBookings(s.getMaxWaitingBookings())
            .maxActiveGigs(s.getMaxActiveGigs())
            .gigPhotosPerDay(s.getGigPhotosPerDay())
            .profilePhotosPerDay(s.getProfilePhotosPerDay())
            .reviewPhotosPerDay(s.getReviewPhotosPerDay())
            .gcashQrUrl(s.getGcashQrUrl())
            .displayQrUrl(s.getDisplayQrUrl())
            .gcashAccountName(s.getGcashAccountName())
            .gcashMobileNumber(s.getGcashMobileNumber())
            .updatedAt(s.getUpdatedAt())
            .build();
    }
}
