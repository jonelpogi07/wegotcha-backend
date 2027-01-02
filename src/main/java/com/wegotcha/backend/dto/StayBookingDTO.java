package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.PaymentMethod;
import com.wegotcha.backend.domain.PropertyType;
import com.wegotcha.backend.domain.StayStatus;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Getter
@Builder
public class StayBookingDTO {
    private Long id;
    private StayStatus status;
    private PropertySummary property;
    private RoomSummary roomType;
    private GuestSummary guest;
    private Long ownerId;
    private Integer quantity;
    private Integer guests;
    private LocalDate checkIn;
    private LocalDate checkOut;
    private Integer nights;
    private Double totalPrice;
    private Integer serviceFeePercent;
    private Double serviceFee;
    /** totalPrice + serviceFee: what the guest pays the host. */
    private Double clientTotal;
    private Double counterTotal;
    /** OWNER or GUEST: who sent the pending counter; null when none. */
    private String counterParty;
    private Integer counterRound;
    private Double originalTotal;
    private Boolean negotiable;
    private PaymentMethod paymentMethod;
    private Integer downpaymentPercent;
    private Double downpaymentAmount;
    private LocalDateTime paymentDeadline;
    private LocalDateTime paymentSubmittedAt;
    private String paymentReference;
    private String paymentProofUrl;
    private LocalDateTime paymentConfirmedAt;
    /** Pesos the host must return after a cancel; 0 when the host keeps it, null when nothing was paid. */
    private Double downpaymentRefund;
    /** Only for the guest, and only while there is something to pay. */
    private String hostGcashAccountName;
    private String hostGcashNumber;
    private String hostGcashQrUrl;
    private String cancelReason;
    private Boolean cancelledByOwner;
    private java.time.LocalDateTime noShowDisputedAt;
    /** Check-out passed without a used code, so the host is asked if the guest stayed. */
    private Boolean askedIfStayed;
    /** GUEST, OWNER or ADMIN when status is CANCELLED, else null. */
    private String cancelledBy;
    private Long threadId;
    private LocalDateTime createdAt;

    @Getter
    @Builder
    public static class PropertySummary {
        private Long id;
        private String name;
        private PropertyType type;
        private String thumbnailImage;
        private String city;
        private String barangay;
        private LocalTime checkInTime;
        private LocalTime checkOutTime;
        /** For directions: only while the stay is confirmed or checked in, and only when it has a pin. */
        private PinDTO location;
    }

    @Getter
    @Builder
    public static class RoomSummary {
        private Long id;
        private String name;
        /** The room's first photo; null when it has none. */
        private String photo;
    }

    @Getter
    @Builder
    public static class GuestSummary {
        private Long id;
        private String fullName;
        private String avatarUrl;
        /** Only while the stay is confirmed or checked in, so the host can call. */
        private String phone;
    }
}
