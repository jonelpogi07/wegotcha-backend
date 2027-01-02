package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A rider handed an order back. They cannot take it again, and too many of these stop new orders for a day. */
@Entity
@Table(name = "rider_drops")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RiderDrop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long userId;
    @Column(nullable = false)
    private Long orderId;
    /** False when the store was closed: the rider could not help it. */
    @Column(nullable = false)
    private boolean counts;
    @Column(nullable = false)
    @Builder.Default
    private LocalDateTime droppedAt = ManilaTime.now();
}
