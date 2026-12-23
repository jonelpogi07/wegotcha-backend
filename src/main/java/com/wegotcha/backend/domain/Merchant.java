package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity
@EntityListeners(com.wegotcha.backend.service.AdminAlerts.class)
@Table(name = "merchants", indexes = {
        @Index(name = "idx_merchant_owner", columnList = "owner_id"),
        @Index(name = "idx_merchant_barangay_city", columnList = "barangay,city"),
        @Index(name = "idx_merchant_open", columnList = "is_open"),
        @Index(name = "idx_merchant_review_status", columnList = "is_verified,is_active")
}, uniqueConstraints = @UniqueConstraint(name = "uk_merchant_owner", columnNames = "owner_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Merchant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User owner;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(length = 500)
    private String tagline;
    @Column(length = 1000)
    private String bannerImage;
    @ElementCollection
    @CollectionTable(
            name = "merchant_categories",
            joinColumns = @JoinColumn(name = "merchant_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"merchant_id", "category"}))
    @Column(name = "category", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private Set<MerchantCategory> categories = new LinkedHashSet<>();
    @Column(nullable = false, length = 120)
    private String barangay;
    @Column(nullable = false, length = 120)
    private String city;
    private Double lat;
    private Double lng;
    @Column(name = "is_open", nullable = false)
    @Builder.Default
    private Boolean isOpen = true;
    @Column(name = "is_verified", nullable = false, columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean isVerified = false;
    @Column(name = "is_active", nullable = false, columnDefinition = "boolean default true")
    @Builder.Default
    private Boolean isActive = true;
    @Builder.Default
    private Double ratingAverage = 0.0;
    @Builder.Default
    private Integer ratingCount = 0;
    @Builder.Default
    private Integer prepTimeMin = 15;
    @Builder.Default
    private Integer prepTimeMax = 20;
    @Column(name = "completion_gig_coins_deduction", nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer completionGigCoinsDeduction = 0;
    @Column(name = "completion_fee_percent", nullable = false, columnDefinition = "integer default 10")
    @Builder.Default
    private Integer completionFeePercent = 10;
    @Column(name = "gig_post_cost", columnDefinition = "integer")
    private Integer gigPostCost;
    @Column(name = "screening_unlock_cost")
    private Integer screeningUnlockCost;
    /** Where the client sends the order money. Shown to a client only on that order's payment screen. */
    @Column(name = "gcash_account_name", length = 100)
    private String gcashAccountName;
    @Column(name = "gcash_mobile_number", length = 20)
    private String gcashNumber;
    @Column(name = "gcash_qr_url", length = 1000)
    private String gcashQrUrl;
    /** One opening window per day, Manila time. Defaults to 8:00 AM - 9:00 PM. */
    @Column(name = "open_time", columnDefinition = "time default '08:00:00'")
    @Builder.Default
    private LocalTime openTime = LocalTime.of(8, 0);
    @Column(name = "close_time", columnDefinition = "time default '21:00:00'")
    @Builder.Default
    private LocalTime closeTime = LocalTime.of(21, 0);
    /** When true, the open window is ignored and the store only follows the isOpen switch. */
    @Column(name = "open_24_hours", columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean open24Hours = false;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
    @OneToMany(mappedBy = "merchant", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<MerchantProduct> products = new ArrayList<>();

    @PrePersist
    private void applyGigCoinDefaults() {
        if (completionGigCoinsDeduction == null) completionGigCoinsDeduction = 0;
    }

    public LocalTime openTimeOrDefault() { return openTime == null ? LocalTime.of(8, 0) : openTime; }

    public LocalTime closeTimeOrDefault() { return closeTime == null ? LocalTime.of(21, 0) : closeTime; }

    public boolean open24HoursOrDefault() { return Boolean.TRUE.equals(open24Hours); }

    /** Open switch is on and the given Manila time is inside the store's window (or the store is open 24 hours). */
    public boolean acceptsOrdersAt(LocalTime time) {
        if (!Boolean.TRUE.equals(isOpen)) return false;
        if (open24HoursOrDefault()) return true;
        return !time.isBefore(openTimeOrDefault()) && time.isBefore(closeTimeOrDefault());
    }

    /** True when the store has somewhere to receive the order money. */
    public boolean hasPaymentDetails() {
        return gcashNumber != null && !gcashNumber.isBlank() && gcashQrUrl != null && !gcashQrUrl.isBlank();
    }
}
