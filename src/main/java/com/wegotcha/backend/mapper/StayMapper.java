package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.PinDTO;
import com.wegotcha.backend.dto.StayBookingDTO;
import com.wegotcha.backend.service.ChatNotificationService;

import java.time.temporal.ChronoUnit;

public final class StayMapper {
    private StayMapper() {}

    /** Admin moderation cancels store no canceller, so CANCELLED with a null cancelledBy means ADMIN. */
    public static String cancelledBy(StayBooking b) {
        if (b.getStatus() != StayStatus.CANCELLED) return null;
        User c = b.getCancelledBy();
        if (c == null) return "ADMIN";
        return c.getId().equals(b.getProperty().getOwner().getId()) ? "OWNER" : "GUEST";
    }

    public static StayBookingDTO toDto(StayBooking b, User viewer) {
        Property p = b.getProperty();
        boolean pays = viewer != null && viewer.getId().equals(b.getGuest().getId()) && (b.getStatus() == StayStatus.AWAITING_PAYMENT
                || b.getStatus() == StayStatus.CONFIRMED || b.getStatus() == StayStatus.CHECKED_IN);
        boolean on = b.getStatus() == StayStatus.CONFIRMED || b.getStatus() == StayStatus.CHECKED_IN;
        User g = b.getGuest();
        Long ownerId = p.getOwner().getId();
        return StayBookingDTO.builder()
                .id(b.getId())
                .status(b.getStatus())
                .property(StayBookingDTO.PropertySummary.builder()
                        .id(p.getId()).name(p.getName()).type(p.getType()).thumbnailImage(p.getThumbnailImage())
                        .city(p.getCity()).barangay(p.getBarangay())
                        .checkInTime(p.getCheckInTime()).checkOutTime(p.getCheckOutTime())
                        .location(on && p.getLat() != null && p.getLng() != null ? new PinDTO(p.getLat(), p.getLng(), null) : null).build())
                .roomType(StayBookingDTO.RoomSummary.builder()
                        .id(b.getRoomType().getId()).name(b.getRoomType().getName())
                        .photo(b.getRoomType().getPhotos().stream().filter(u -> u != null && !u.isBlank()).findFirst().orElse(null)).build())
                .guest(StayBookingDTO.GuestSummary.builder()
                        .id(g.getId())
                        .fullName(((g.getFirstName() == null ? "" : g.getFirstName()) + " "
                                + (g.getLastName() == null ? "" : g.getLastName())).trim())
                        .avatarUrl(g.getProfileImage())
                        .phone(on ? g.getPhone() : null)
                        .build())
                .ownerId(ownerId)
                .quantity(b.getQuantity())
                .guests(b.getGuests())
                .checkIn(b.getCheckIn())
                .checkOut(b.getCheckOut())
                .nights((int) ChronoUnit.DAYS.between(b.getCheckIn(), b.getCheckOut()))
                .totalPrice(b.getTotalPrice())
                .serviceFeePercent(b.getServiceFeePercent())
                .serviceFee(b.getServiceFee() == null ? 0.0 : b.getServiceFee())
                .clientTotal((b.getTotalPrice() == null ? 0.0 : b.getTotalPrice())
                        + (b.getServiceFee() == null ? 0.0 : b.getServiceFee()))
                .counterTotal(b.getCounterTotal())
                .counterParty(b.getCounterParty() == null ? null : b.getCounterParty().name())
                .counterRound(b.getCounterRound() == null ? 0 : b.getCounterRound())
                .negotiable(b.isNegotiable())
                .originalTotal(b.getOriginalTotal() != null ? b.getOriginalTotal() : b.getTotalPrice())
                .paymentMethod(b.getPaymentMethod())
                .downpaymentPercent(b.getDownpaymentPercent())
                .downpaymentAmount(b.getDownpaymentAmount())
                .paymentDeadline(b.getPaymentDeadline())
                .paymentSubmittedAt(b.getPaymentSubmittedAt())
                .paymentReference(b.getPaymentReference())
                .paymentProofUrl(b.getPaymentProofUrl())
                .paymentConfirmedAt(b.getPaymentConfirmedAt())
                .downpaymentRefund(b.getDownpaymentRefund())
                .hostGcashAccountName(pays ? p.getOwner().getGcashAccountName() : null)
                .hostGcashNumber(pays ? p.getOwner().getGcashNumber() : null)
                .hostGcashQrUrl(pays ? p.getOwner().getGcashQrUrl() : null)
                .cancelReason(b.getCancelReason())
                .noShowDisputedAt(b.getNoShowDisputedAt())
                .askedIfStayed(b.getStatus() == StayStatus.CONFIRMED && !com.wegotcha.backend.common.ManilaTime.today().isBefore(b.getCheckOut()))
                .cancelledBy(cancelledBy(b))
                .cancelledByOwner(b.getCancelledBy() != null && b.getCancelledBy().getId().equals(ownerId))
                .threadId(ChatNotificationService.stayThreadId(b.getId()))
                .createdAt(b.getCreatedAt())
                .build();
    }
}
