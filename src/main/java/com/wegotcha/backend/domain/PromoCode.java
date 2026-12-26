package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A code the admin gives out. Kept after it ends, so nobody can use the same one twice. */
@Entity
@Table(name = "promo_codes", uniqueConstraints = @UniqueConstraint(name = "uk_promo_codes_code", columnNames = "code"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PromoCode {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 20)
    private String code;
    @Column(nullable = false)
    private Integer coins;
    @Column(name = "max_uses", nullable = false)
    private Integer maxUses;
    @Builder.Default
    @Column(nullable = false, columnDefinition = "integer default 0")
    private Integer used = 0;
    /** Null means no end date. */
    @Column(name = "last_day")
    private LocalDate lastDay;
    @Builder.Default
    @Column(nullable = false, columnDefinition = "boolean default true")
    private Boolean active = true;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
