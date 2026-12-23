package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A code an admin texts by hand to prove a user owns their number. A null code is finished. */
@Entity
@Table(name = "phone_codes")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PhoneCode {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;
    @Column(length = 6)
    private String code;
    @Column(nullable = false)
    @Builder.Default
    private Integer tries = 0;
    @Column(nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    private LocalDateTime sentAt;
}
