package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "system_settings")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SystemSettings {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    @Builder.Default
    private Integer newAccountFreeGigCoins = 2;
    /** Server-side GCash exchange rate: GigCoins credited per 1 PHP of top-up. */
    @Column(nullable = false, columnDefinition = "integer default 1")
    @Builder.Default
    private Integer gcashGigCoinsPerPhp = 1;
    @Column(nullable = false)
    @Builder.Default
    private Integer standardGigPostCost = 1;
    @Column(nullable = false, columnDefinition = "integer default 25")
    @Builder.Default
    private Integer standardScreeningUnlockCost = 25;
    /** Percent of the agreed price the hired worker pays in GigCoins when the gig is completed. */
    @Column(columnDefinition = "integer default 10")
    @Builder.Default
    private Integer gigsterFeePercent = 10;
    /** The old flat fee. Only for gigs whose worker was hired before the percent existed. */
    @Column(nullable = false, columnDefinition = "integer default 25")
    @Builder.Default
    private Integer gigsterBookingFee = 25;
    @Column(nullable = false, columnDefinition = "integer default 20")
    @Builder.Default
    private Integer minGigRate = 20;
    @Column(nullable = false)
    @Builder.Default
    private Boolean merchantsEnabled = true;
    @Column(nullable = false)
    @Builder.Default
    private Boolean servicesEnabled = true;
    @Column(nullable = false, columnDefinition = "boolean default true")
    @Builder.Default
    private Boolean propertiesEnabled = true;

    @Column(nullable = false, columnDefinition = "integer default 39")
    @Builder.Default
    private Integer riderBaseFee = 39;
    @Column(nullable = false, columnDefinition = "double precision default 2.0")
    @Builder.Default
    private Double riderBaseKm = 2.0;
    @Column(nullable = false, columnDefinition = "integer default 1")
    @Builder.Default
    private Integer riderFeePerTenthKm = 1;
    @Column(nullable = false, columnDefinition = "double precision default 15.0")
    @Builder.Default
    private Double riderMaxKm = 15.0;
    @Column(nullable = false, columnDefinition = "integer default 3")
    @Builder.Default
    private Integer codUnlockOrders = 3;
    @Column(nullable = false, columnDefinition = "integer default 1000")
    @Builder.Default
    private Integer codMaxOrderTotal = 1000;
    @Column(nullable = false, columnDefinition = "integer default 10")
    @Builder.Default
    private Integer merchantResponseMinutes = 10;
    @Column(nullable = false, columnDefinition = "integer default 10")
    @Builder.Default
    private Integer paymentWindowMinutes = 10;
    @Column(nullable = false, columnDefinition = "integer default 20")
    @Builder.Default
    private Integer riderSearchMinutes = 20;
    @Column(nullable = false, columnDefinition = "double precision default 5.0")
    @Builder.Default
    private Double riderDispatchRadiusKm = 5.0;

    /** How far a pickup may be for a rider to see it. Never less than the radius that lets a store take orders, or nobody would see them. */
    public double riderPickupKm() {
        return Math.max(riderMaxKm, riderDispatchRadiusKm);
    }
    @Column(nullable = false, columnDefinition = "integer default 2")
    @Builder.Default
    private Integer riderDispatchExclusiveMinutes = 2;
    @Column(nullable = false, columnDefinition = "integer default 1")
    @Builder.Default
    private Integer riderMaxActiveOrders = 1;
    @Column(nullable = false, columnDefinition = "integer default 15")
    @Builder.Default
    private Integer riderConfirmMinutes = 15;
    @Column(nullable = false, columnDefinition = "integer default 3")
    @Builder.Default
    private Integer riderStaleHours = 3;
    @Column(nullable = false, columnDefinition = "boolean default true")
    @Builder.Default
    private Boolean ridersEnabled = true;
    /** On: a store takes orders only while an approved rider is near it. Off while there are no riders yet. */
    @Column(nullable = false, columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean riderNearRequired = false;

    /** GigCoins for a finished invite. Both 0 means invites are off. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer inviteInviterCoins = 0;
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer inviteFriendCoins = 0;

    /** Photo and gig limits per person. 0 means no limit. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer maxActiveGigs = 0;
    /** What one client may have waiting for an answer at the same time; 0 means no limit. */
    @Column(nullable = false, columnDefinition = "integer default 5")
    @Builder.Default
    private Integer maxWaitingBookings = 5;
    /** What one client may have waiting for an answer at the same time; 0 means no limit. */
    @Column(nullable = false, columnDefinition = "integer default 3")
    @Builder.Default
    private Integer maxWaitingStays = 3;
    /** What one client may have waiting for an answer at the same time; 0 means no limit. */
    @Column(nullable = false, columnDefinition = "integer default 3")
    @Builder.Default
    private Integer maxWaitingOrders = 3;
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer gigPhotosPerDay = 0;
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer profilePhotosPerDay = 0;
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer reviewPhotosPerDay = 0;

    @Column(length = 1000)
    private String gcashQrUrl;
    @Column(length = 1000)
    private String displayQrUrl;
    @Column(length = 200)
    private String gcashAccountName;
    @Column(length = 30)
    private String gcashMobileNumber;
    /** Admin numbers leave out work before this date. Null counts everything. */
    private java.time.LocalDate countFrom;

    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
    private String updatedBy;

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = ManilaTime.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = ManilaTime.now();
    }
}
