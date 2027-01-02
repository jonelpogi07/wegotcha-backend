package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@EntityListeners(com.wegotcha.backend.service.OrderSaved.class)
@Table(name = "merchant_orders", indexes = {
        @Index(name = "idx_merchant_orders_merchant", columnList = "merchant_id, created_at DESC"),
        @Index(name = "idx_merchant_orders_client", columnList = "client_id, created_at DESC"),
        @Index(name = "idx_merchant_orders_status", columnList = "status"),
        @Index(name = "idx_merchant_orders_rider_delivered", columnList = "rider_id, delivered_at"),
        @Index(name = "idx_merchant_orders_reference", columnList = "reference_number")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MerchantOrder {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "merchant_id", nullable = false)
    private Merchant merchant;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_id", nullable = false)
    private User client;

    /** Null until a rider accepts; set atomically by MerchantOrderRepository.claim. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rider_id")
    private PartnerRider rider;

    @ElementCollection
    @CollectionTable(name = "merchant_order_items", joinColumns = @JoinColumn(name = "order_id"))
    @Builder.Default
    private List<OrderItem> items = new ArrayList<>();

    private Double itemSubtotal;
    private Integer feePercent;
    private Integer feeGigCoins;
    /** Service fee in pesos the client pays to the store; same whole number as feeGigCoins. 0 on old orders. */
    @Builder.Default
    private Double serviceFee = 0.0;

    private String barangay;
    private String city;
    private String landmark;
    private Double dropoffLat;
    private Double dropoffLng;
    private String dropoffLabel;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private RiderPaymentMethod paymentMethod;
    private Double distanceKm;
    private Boolean distanceEstimated;
    private Integer deliveryFee;

    @Column(name = "reference_number", length = 100)
    private String referenceNumber;
    @Column(length = 1000)
    private String proofUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private MerchantOrderStatus status = MerchantOrderStatus.PENDING_MERCHANT;

    @Column(length = 500)
    private String declineReason;

    private LocalDateTime merchantDeadline;
    private LocalDateTime searchStartedAt;
    /** Set by the dispatch sweep once the 2-5 km ring was pushed; cleared whenever the order re-enters SEARCHING_RIDER. */
    private LocalDateTime ringWidenedAt;
    private LocalDateTime riderAcceptedAt;
    private LocalDateTime paymentDeadline;
    private LocalDateTime paymentSubmittedAt;
    private LocalDateTime paymentConfirmedAt;
    private LocalDateTime statusChangedAt;
    /** The rider says they handed the order over; it becomes DELIVERED when the client confirms (or after a day). */
    private LocalDateTime riderDeliveredAt;
    private LocalDateTime deliveredAt;
    private LocalDateTime flaggedAt;
    @Column(length = 300)
    private String flagReason;
    /** The store says it handed the delivery fee to the rider in cash at pickup. */
    private LocalDateTime riderFeePaidAt;
    /** The rider says the store did not hand the fee over. */
    private LocalDateTime riderFeeReportedAt;
    /** The sweep added this unpaid fee to the admin queue. */
    private LocalDateTime riderFeeUnpaidFlaggedAt;
    /** The rider's photo of the closed store, for the admin who settles the report. */
    @Column(length = 1000)
    private String notTherePhotoUrl;
    /** The rider's photo of the items at the store, for a complaint about missing or damaged items. */
    @Column(length = 1000)
    private String pickupPhotoUrl;
    @Builder.Default
    private Integer notReceivedCount = 0;
    /** The payment the store refused the first time; the client may send another one over it. */
    @Column(length = 100)
    private String firstReferenceNumber;
    @Column(length = 1000)
    private String firstProofUrl;
    /** The rider is at the client's pin and nobody answers. Cleared when the rider leaves the pin. */
    private LocalDateTime waitStartedAt;
    /** The last time the rider's phone showed them at the pin. */
    private LocalDateTime waitSeenAt;
    /** The rider waited long enough and is bringing the order back; still PICKED_UP until the store has it. */
    private LocalDateTime returnStartedAt;
    private LocalDateTime returnedAt;
    /** A rider handed the order back after cooking started: where the next rider goes on. */
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private MerchantOrderStatus resumeStatus;
    /** Not stored: the rider who just left, so their progress bar goes away. */
    @Transient
    private Long formerRiderUserId;

    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();

    /** The client sent proof, the store said the money did not arrive, and no new proof came. Nobody knows who is right. */
    public boolean paymentRefused() {
        return notReceivedCount != null && notReceivedCount > 0 && paymentSubmittedAt == null && paymentConfirmedAt == null;
    }

    @PreUpdate
    void touch() { updatedAt = ManilaTime.now(); }
}
