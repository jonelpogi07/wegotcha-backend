package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@EntityListeners(com.wegotcha.backend.service.AdminAlerts.class)
@Table(name = "properties", indexes = {
        @Index(name = "idx_property_owner", columnList = "owner_id"),
        @Index(name = "idx_property_review_status", columnList = "is_verified,is_active")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Property {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User owner;
    @Column(nullable = false, length = 120)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PropertyType type;
    @Column(length = 2000)
    private String description;
    @Column(length = 1000)
    private String thumbnailImage;
    @ElementCollection
    @CollectionTable(name = "property_photos", joinColumns = @JoinColumn(name = "property_id"))
    @Column(name = "photo_url", length = 1000)
    @Builder.Default
    private List<String> photos = new ArrayList<>();
    @Column(nullable = false, length = 120)
    private String barangay;
    @Column(nullable = false, length = 120)
    private String city;
    private Double lat;
    private Double lng;
    private LocalTime checkInTime;
    private LocalTime checkOutTime;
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
    @Column(name = "completion_gig_coins_deduction", nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer completionGigCoinsDeduction = 0;
    /** Percent commission on the final stay total; null means the default 10. */
    @Column(name = "completion_fee_percent")
    private Integer completionFeePercent;
    /** Part of the stay a guest pays up front to hold the dates: 0, 20, 30 or 50. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer downpaymentPercent = 0;
    @Column(name = "owner_cancellation_count", nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer ownerCancellationCount = 0;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
}
