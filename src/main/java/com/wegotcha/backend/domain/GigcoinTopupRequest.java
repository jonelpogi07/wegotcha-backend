package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Entity
@EntityListeners(com.wegotcha.backend.service.AdminAlerts.class)
@Table(name = "gigcoin_topup_requests", indexes = {
    @Index(name = "idx_topup_requests_user", columnList = "user_id, created_at DESC"),
    @Index(name = "idx_topup_requests_status", columnList = "status"),
    @Index(name = "idx_topup_requests_reference", columnList = "reference_number")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GigcoinTopupRequest {
    public static final String DEFAULT_PAYMENT_METHOD = "GCASH";

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private Integer gigcoinsAmount;

    @Column(nullable = false)
    private Integer amountPhp;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String paymentMethod = DEFAULT_PAYMENT_METHOD;

    @Column(nullable = false, length = 100)
    private String referenceNumber;

    @Column(length = 1000)
    private String proofUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private TopupStatus status = TopupStatus.PENDING;

    @Column(length = 1000)
    private String adminNote;

    @Column(name = "reviewed_by_user_id")
    private Long reviewedByUserId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_user_id", insertable = false, updatable = false)
    private User reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();

    @PrePersist
    void onCreate() {
        if (this.status == null) this.status = TopupStatus.PENDING;
        if (this.paymentMethod == null || this.paymentMethod.isBlank()) {
            this.paymentMethod = DEFAULT_PAYMENT_METHOD;
        }
        if (this.createdAt == null) this.createdAt = ManilaTime.now();
    }
}
