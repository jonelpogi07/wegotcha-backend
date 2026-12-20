package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "user_blocks", uniqueConstraints = {
        @UniqueConstraint(name = "uq_user_blocks_pair", columnNames = {"blocker_id", "blocked_id"})
}, indexes = {
        @Index(name = "idx_user_blocks_blocked", columnList = "blocked_id")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserBlock {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "blocker_id", nullable = false)
    private User blocker;
    @ManyToOne(optional = false)
    @JoinColumn(name = "blocked_id", nullable = false)
    private User blocked;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
}
