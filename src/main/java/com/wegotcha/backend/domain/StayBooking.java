package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "stay_bookings", indexes = {
        @Index(name = "idx_stay_room_status_dates", columnList = "room_type_id,status,check_in,check_out"),
        @Index(name = "idx_stay_guest", columnList = "guest_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StayBooking {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User guest;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Property property;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private RoomType roomType;
    @Column(nullable = false)
    private Integer quantity;
    @Column(name = "check_in", nullable = false)
    private LocalDate checkIn;
    @Column(name = "check_out", nullable = false)
    private LocalDate checkOut;
    @Column(nullable = false)
    private Integer guests;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod paymentMethod;
    @Column(nullable = false)
    private Double totalPrice;
    /** Saved service fee percent and peso amount for this stay; 0 on old bookings. */
    private Integer serviceFeePercent;
    @Builder.Default
    private Double serviceFee = 0.0;
    /** Total the guest asked for before any counter; never changes. */
    private Double originalTotal;
    /** Guest opted in to price negotiation; false means counters are rejected. */
    @Column(nullable = false)
    @Builder.Default
    private boolean negotiable = false;
    /** Pending counter total (null when none). Applies to this booking only, never to the room price. */
    private Double counterTotal;
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private StayCounterParty counterParty;
    @Column(nullable = false)
    @Builder.Default
    private Integer counterRound = 0;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StayStatus status;
    @Column(length = 500)
    private String cancelReason;
    @ManyToOne(fetch = FetchType.LAZY)
    private User cancelledBy;
    private LocalDateTime cancelledAt;
    private LocalDateTime completedAt;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
}
