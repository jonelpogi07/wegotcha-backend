package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.MerchantCategory;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Builder(toBuilder = true)
public class MerchantDTO {
    private Long id;
    private Long ownerId;
    private String name;
    private String tagline;
    private String bannerImage;
    private List<MerchantCategory> categories;
    private String barangay;
    private String city;
    /** The owner's manual switch, as stored. */
    private Boolean isOpen;
    private Boolean isVerified;
    private Boolean isActive;
    private Double ratingAverage;
    private Integer ratingCount;
    private Integer prepTimeMin;
    private Integer prepTimeMax;
    private Integer gigPostCost;
    private Integer completionFeePercent;
    private Double lat;
    private Double lng;
    private Integer screeningUnlockCost;
    /** "HH:mm", Manila time. */
    private String openTime;
    /** "HH:mm", Manila time. */
    private String closeTime;
    /** True when the store accepts orders any time its open switch is on. */
    private Boolean open24Hours;
    /** The switch is on, the current Manila time is inside the open window, and the store has GCash details. */
    private Boolean acceptingOrders;
    /** False while the store has no GCash details; checkout refuses every order until it does. */
    private Boolean canReceivePayment;
    /** Only on the store's own page (null in lists): a partner rider was last seen close enough to deliver from here. */
    private Boolean ridersNearby;
    /** Owner-only: the store's GCash, never sent to other viewers or on the public store page. */
    private String gcashAccountName;
    private String gcashNumber;
    private String gcashQrUrl;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<MerchantProductDTO> products;
}
