package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@EntityListeners(com.wegotcha.backend.service.AdminAlerts.class)
@Table(name = "service_providers", indexes = {
        @Index(name = "idx_sp_owner", columnList = "owner_id"),
        @Index(name = "idx_sp_barangay_city", columnList = "barangay,city"),
        @Index(name = "idx_sp_available", columnList = "is_available"),
        @Index(name = "idx_sp_review_status", columnList = "is_verified,is_active")
}, uniqueConstraints = @UniqueConstraint(name = "uk_service_provider_owner", columnNames = "owner_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ServiceProvider {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User owner;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(length = 2000)
    private String bio;
    @Column(length = 1000)
    private String thumbnailImage;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ServiceCategory category;
    @Column(nullable = false, length = 120)
    private String barangay;
    @Column(nullable = false, length = 120)
    private String city;
    private Double lat;
    private Double lng;
    @Column(name = "is_available", nullable = false)
    @Builder.Default
    private Boolean isAvailable = true;
    @Column(name = "is_verified", nullable = false, columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean isVerified = false;
    @Column(name = "is_active", nullable = false, columnDefinition = "boolean default true")
    @Builder.Default
    private Boolean isActive = true;
    /** The owner closed it. An admin who hides it only changes isActive, and the owner cannot undo that. */
    private LocalDateTime closedAt;
    @Builder.Default
    private Double ratingAverage = 0.0;
    @Builder.Default
    private Integer ratingCount = 0;
    @Column(length = 120)
    private String responseTimeEstimate;
    @Builder.Default
    private Double startingRate = 350.0;
    @Column(name = "completion_gig_coins_deduction", nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer completionGigCoinsDeduction = 0;
    /** Percent commission on the job amount; null means the default 10. */
    @Column(name = "completion_fee_percent")
    private Integer completionFeePercent;
    @Column(name = "gig_post_cost", columnDefinition = "integer")
    private Integer gigPostCost;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
    @OneToMany(mappedBy = "provider", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<ServicePackage> packages = new ArrayList<>();

    @PrePersist
    private void applyGigCoinDefaults() {
        if (completionGigCoinsDeduction == null) completionGigCoinsDeduction = 0;
    }
}
