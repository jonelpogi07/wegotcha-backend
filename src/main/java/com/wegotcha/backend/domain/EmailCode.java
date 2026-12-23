package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A code emailed before sign-up. Only the newest one per email counts. A null code is finished. */
@Entity
@Table(name = "email_codes")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EmailCode {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String email;
    @Column(length = 6)
    private String code;
    @Column(nullable = false)
    @Builder.Default
    private Integer tries = 0;
    @Column(nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
}
