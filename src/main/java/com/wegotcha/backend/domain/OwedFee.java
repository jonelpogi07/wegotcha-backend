package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** The part of a system fee the balance could not cover. GigCoinLedgerService takes it first when GigCoins come in. */
@Entity
@Table(name = "owed_fees")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OwedFee {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long userId;
    @Column(nullable = false)
    private Integer amount;
    /** The kind of fee, so paying it later still counts as that kind. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private TransactionType type;
    @Column(nullable = false, length = 400)
    private String description;
    private Long jobId;
    @Column(nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
}
