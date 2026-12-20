package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "gig_coin_transactions", indexes = {
    @Index(name = "idx_gct_user", columnList = "user_id"),
    @Index(name = "idx_gct_merchant", columnList = "merchant_id"),
    @Index(name = "idx_gct_service_provider", columnList = "service_provider_id"),
    @Index(name = "idx_gct_job", columnList = "job_id"),
    @Index(name = "idx_gct_type_created", columnList = "type,created_at")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GigCoinTransaction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private User user;
    @ManyToOne(fetch = FetchType.LAZY)
    private Merchant merchant;
    @ManyToOne(fetch = FetchType.LAZY)
    private ServiceProvider serviceProvider;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private TransactionType type;
    @Column(nullable = false)
    private Integer amount;
    @Column(nullable = false)
    private Integer balanceAfter;
    @Column(length = 500)
    private String description;
    @ManyToOne(fetch = FetchType.LAZY)
    private JobPost job;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    private String createdBy;
}
