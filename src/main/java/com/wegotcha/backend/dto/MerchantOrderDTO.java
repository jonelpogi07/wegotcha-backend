package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.*;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Builder
public class MerchantOrderDTO {
    private Long id;
    private Long merchantId;
    private String merchantName;
    private String merchantImage;
    /** The first ordered product that has a picture; null when none has. */
    private String photo;
    private Integer merchantPrepTimeMin;
    private Integer merchantPrepTimeMax;
    private Long clientId;
    private String clientName;
    private String clientAvatarUrl;
    /** The customer's number, only for the rider while they carry the order. */
    private String clientPhone;
    private List<OrderItem> items;
    private Double itemSubtotal;
    private Integer feePercent;
    private Integer feeGigCoins;
    /** Service fee in pesos included in totalPayable; 0 on old orders. */
    private Double serviceFee;
    private RiderPaymentMethod paymentMethod;
    private Double distanceKm;
    private Boolean distanceEstimated;
    private Integer deliveryFee;
    private Double totalPayable;
    private Double merchantLat;
    private Double merchantLng;
    private RiderView rider;
    private Double dropoffLat;
    private Double dropoffLng;
    private String dropoffLabel;
    private String barangay;
    private String city;
    private String landmark;
    private String referenceNumber;
    private String proofUrl;
    /** Admin only: the payment the store refused the first time. */
    private String firstReferenceNumber;
    private String firstProofUrl;
    private MerchantOrderStatus status;
    private String declineReason;
    private LocalDateTime merchantDeadline;
    private LocalDateTime searchStartedAt;
    private LocalDateTime riderAcceptedAt;
    private LocalDateTime paymentDeadline;
    private LocalDateTime paymentSubmittedAt;
    private LocalDateTime paymentConfirmedAt;
    private LocalDateTime statusChangedAt;
    private LocalDateTime deliveredAt;
    private LocalDateTime flaggedAt;
    private String flagReason;
    /** The rider's photo of the closed store; only an admin gets it. */
    private String notTherePhotoUrl;
    /** The rider's photo of the items at the store. */
    private String pickupPhotoUrl;
    private Integer notReceivedCount;
    /** The client has paid (or it is COD), so they can report a rider who goes quiet. */
    private Boolean canReportRider;
    /** The rider says they handed the order over; the client still has to confirm. */
    private LocalDateTime riderDeliveredAt;
    /** The viewing client already rated this order's rider, so the app hides "Rate your rider". */
    private Boolean riderRated;
    private Boolean storeRated;
    /** Chat thread between the client and the rider; null until a rider is attached. */
    private Long chatThreadId;
    /** Chat thread between the client and the store, for those two and the store's staff; null once it closed. */
    private Long storeChatThreadId;
    /** Chat thread between the rider and the store, for those two and the store's staff; null without a rider or once it closed. */
    private Long riderStoreChatThreadId;
    /** Only for the order's client and the merchant owner while a rider is attached and the order is active. */
    private RiderLocationDTO riderLocation;
    /** The store's GCash, filled only for the order's client while the order waits for payment. */
    private String merchantGcashAccountName;
    private String merchantGcashNumber;
    private String merchantGcashQrUrl;
    /** The store handed the delivery fee to the rider at pickup. */
    private LocalDateTime riderFeePaidAt;
    /** The rider says the store did not hand the fee over. */
    private LocalDateTime riderFeeReportedAt;
    /** The rider is at the client's pin: the client has until waitEndsAt. */
    private LocalDateTime waitStartedAt;
    private LocalDateTime waitEndsAt;
    /** The rider's phone went quiet during the wait, so the client can report the order again. */
    private Boolean waitSilent;
    /** Nobody came: the order is on its way back to the store. */
    private LocalDateTime returnStartedAt;
    private LocalDateTime returnedAt;
    /** Set while a new rider is searched for an order the store already started. */
    private MerchantOrderStatus resumeStatus;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** Narrow rider view for order screens: no location, no ID image, no payment details. */
    public record RiderView(Long id, String name, String avatarUrl, RiderVehicleType vehicleType, String plateNumber, boolean idVerified,
                            Double ratingAverage, Integer ratingCount) {}
}
