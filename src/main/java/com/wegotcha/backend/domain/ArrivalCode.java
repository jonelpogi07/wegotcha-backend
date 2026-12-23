package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** The 4-digit PIN (also inside the QR) that proves two people met. */
@Entity
@Table(name = "arrival_codes")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ArrivalCode {
    public enum Kind { GIG, PICKUP, DELIVERY, STAY }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;
    @Column(name = "ref_id", nullable = false)
    private Long refId;
    @Column(nullable = false, length = 4)
    private String pin;
    @Column(nullable = false)
    private int attempts;
    private LocalDateTime lockedUntil;
}
