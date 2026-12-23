package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@EntityListeners(com.wegotcha.backend.service.AdminAlerts.class)
@Table(name = "partner_riders", indexes = {
        @Index(name = "idx_partner_rider_status", columnList = "status")
}, uniqueConstraints = @UniqueConstraint(name = "uk_partner_rider_user", columnNames = "user_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PartnerRider {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    @Builder.Default
    private PartnerRiderStatus status = PartnerRiderStatus.PENDING_ADMIN;
    /** Only on riders from before the shared ID check. */
    @Column(length = 1000)
    private String validIdUrl;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RiderVehicleType vehicleType;
    @Column(length = 12)
    private String plateNumber;
    @Column(nullable = false, length = 100)
    private String gcashAccountName;
    @Column(nullable = false, length = 20)
    private String gcashNumber;
    @Column(nullable = false, length = 1000)
    private String gcashQrUrl;
    @Builder.Default
    @Column(nullable = false)
    private Boolean isAvailable = false;
    private Double lastLat;
    private Double lastLng;
    private LocalDateTime locationUpdatedAt;
    @Column(length = 500)
    private String adminNote;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
}
