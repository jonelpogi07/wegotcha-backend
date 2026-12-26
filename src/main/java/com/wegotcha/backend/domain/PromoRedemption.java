package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One person used one promo code. */
@Entity
@Table(name = "promo_redemptions", uniqueConstraints = @UniqueConstraint(name = "uk_promo_redemptions", columnNames = {"promo_id", "user_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PromoRedemption {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "promo_id", nullable = false)
    private Long promoId;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(nullable = false)
    private Integer coins;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
