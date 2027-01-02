package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.PaymentMethod;
import com.wegotcha.backend.domain.StayStatus;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Builder
public class AdminStayDTO {
    private Long id;
    private StayStatus status;
    private Long propertyId;
    private String propertyName;
    private Long ownerId;
    private String ownerName;
    private Long guestId;
    private String guestName;
    private String roomTypeName;
    private Integer quantity;
    private LocalDate checkIn;
    private LocalDate checkOut;
    private Double totalPrice;
    private PaymentMethod paymentMethod;
    private Double downpaymentAmount;
    private String paymentReference;
    private String paymentProofUrl;
    /** The downpayment the host refused the first time. */
    private String firstPaymentReference;
    private String firstPaymentProofUrl;
    private LocalDateTime paymentConfirmedAt;
    private Double downpaymentRefund;
    /** To compare with the host's ID-checked name. */
    private String ownerGcashName;
    private String cancelReason;
    private Boolean cancelledByOwner;
    /** GUEST, OWNER or ADMIN when status is CANCELLED, else null. */
    private String cancelledBy;
    private LocalDateTime createdAt;
    /** REFUND_DUE, GUEST_SAYS_STAYED or SUSPENDED while an admin must look, else null. */
    private String flagReason;
    private LocalDateTime flaggedAt;
}
