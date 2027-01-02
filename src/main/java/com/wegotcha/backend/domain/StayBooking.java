package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "stay_bookings", indexes = {
        @Index(name = "idx_stay_room_status_dates", columnList = "room_type_id,status,check_in,check_out"),
        @Index(name = "idx_stay_guest", columnList = "guest_id"),
        @Index(name = "idx_stay_property", columnList = "property_id")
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
    /** Stays are fixed price, so new bookings are always false; counters are then rejected. */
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
    /** Copied from the property when requested, so the guest pays what they saw. 0 means pay everything at the property. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer downpaymentPercent = 0;
    @Column(nullable = false, columnDefinition = "double precision default 0")
    @Builder.Default
    private Double downpaymentAmount = 0.0;
    /** Goes up at every payment step, so each alert is a new one. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer downpaymentRound = 0;
    private LocalDateTime paymentDeadline;
    /** Null again when the host says the money did not arrive; the reference and proof stay as evidence. */
    private LocalDateTime paymentSubmittedAt;
    @Column(length = 100)
    private String paymentReference;
    @Column(length = 1000)
    private String paymentProofUrl;
    private LocalDateTime paymentConfirmedAt;
    /** The downpayment the host refused the first time, kept for the admin. */
    @Column(length = 100)
    private String firstPaymentReference;
    @Column(length = 1000)
    private String firstPaymentProofUrl;
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer downpaymentRefusedCount = 0;

    /** The property's check-in time and pin when it was booked. A later edit does not change what the guest agreed to. */
    private java.time.LocalTime checkInTime;
    private Double pinLat;
    private Double pinLng;
    /** The host cancelled an accepted stay or was reported as not there. A declined request is not one. */
    private LocalDateTime hostCancelledAt;

    private static final java.time.LocalTime USUAL_CHECK_IN = java.time.LocalTime.of(14, 0); // for a place that did not set its time

    public void rememberPlace() {
        checkInTime = opensAt();
        pinLat = property.getLat();
        pinLng = property.getLng();
    }

    /** Never null. */
    public java.time.LocalTime opensAt() {
        return checkInTime != null ? checkInTime : property.getCheckInTime() != null ? property.getCheckInTime() : USUAL_CHECK_IN;
    }

    /** Null when the property had no pin. */
    public com.wegotcha.backend.dto.PinDTO pin() {
        Double lat = pinLat != null ? pinLat : property.getLat(), lng = pinLng != null ? pinLng : property.getLng();
        return lat == null || lng == null ? null : new com.wegotcha.backend.dto.PinDTO(lat, lng, null);
    }
    /** Set when the stay ends early: pesos the host must return. Null when nothing was paid. */
    private Double downpaymentRefund;
    @Column(length = 500)
    private String cancelReason;
    @ManyToOne(fetch = FetchType.LAZY)
    private User cancelledBy;
    private LocalDateTime cancelledAt;
    private LocalDateTime completedAt;
    /** The guest answered a no-show with "I was there"; once per stay. */
    private LocalDateTime noShowDisputedAt;
    /** An admin must look at this stay; empty again once they did. The reason stays on record. */
    private LocalDateTime flaggedAt;
    @Column(length = 40)
    private String flagReason;
    /** After check-out without a used code: how often the host was asked if the guest came, and when last. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer checkInAsks = 0;
    private LocalDateTime checkInAskedAt;
    /** The host answered that the guest never came, after check-out. */
    private LocalDateTime saidNoGuestAt;

    public static final String REFUND_DUE = "REFUND_DUE", GUEST_SAYS_STAYED = "GUEST_SAYS_STAYED", SUSPENDED = "SUSPENDED";

    /** Every ending of a stay sets this, so money that must go back always reaches the admin list. */
    public void setDownpaymentRefund(Double pesos) {
        downpaymentRefund = pesos;
        if (pesos != null && pesos > 0) flag(REFUND_DUE);
    }

    public void flag(String reason) {
        flaggedAt = ManilaTime.now();
        flagReason = reason;
    }
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
}
