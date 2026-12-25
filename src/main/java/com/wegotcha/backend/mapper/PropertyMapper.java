package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class PropertyMapper {
    private PropertyMapper() {}

    public static PropertyDTO toDto(Property p, List<RoomType> rooms) {
        User o = p.getOwner();
        return PropertyDTO.builder()
                .id(p.getId())
                .ownerId(o.getId())
                .ownerName(((o.getFirstName() == null ? "" : o.getFirstName()) + " "
                        + (o.getLastName() == null ? "" : o.getLastName())).trim())
                .name(p.getName())
                .type(p.getType())
                .description(p.getDescription())
                .thumbnailImage(p.getThumbnailImage())
                .photos(new ArrayList<>(p.getPhotos()))
                .barangay(p.getBarangay())
                .city(p.getCity())
                .lat(p.getLat())
                .lng(p.getLng())
                .checkInTime(p.getCheckInTime())
                .checkOutTime(p.getCheckOutTime())
                .isVerified(p.getIsVerified())
                .isActive(p.getIsActive())
                .ratingAverage(p.getRatingAverage())
                .ratingCount(p.getRatingCount())
                .fromPrice(rooms.stream().filter(r -> Boolean.TRUE.equals(r.getIsActive()))
                        .map(RoomType::getPricePerNight).min(Comparator.naturalOrder()).orElse(null))
                .completionFeePercent(p.getCompletionFeePercent())
                .downpaymentPercent(p.getDownpaymentPercent())
                .rooms(rooms.stream().map(r -> toRoomDto(r, null)).toList())
                .build();
    }

    public static RoomTypeDTO toRoomDto(RoomType r, Integer freeUnits) {
        return RoomTypeDTO.builder()
                .id(r.getId())
                .name(r.getName())
                .description(r.getDescription())
                .photos(new ArrayList<>(r.getPhotos()))
                .pricePerNight(r.getPricePerNight())
                .maxGuests(r.getMaxGuests())
                .unitCount(r.getUnitCount())
                .isActive(r.getIsActive())
                .freeUnits(freeUnits)
                .build();
    }

    public static RoomBlockDTO toBlockDto(RoomBlock k) {
        return RoomBlockDTO.builder()
                .id(k.getId())
                .roomTypeId(k.getRoomType().getId())
                .startDate(k.getStartDate())
                .endDate(k.getEndDate())
                .units(k.getUnits())
                .note(k.getNote())
                .build();
    }

    public static PropertyBookingDTO toBookingDto(StayBooking b) {
        User g = b.getGuest();
        return PropertyBookingDTO.builder()
                .id(b.getId())
                .roomTypeId(b.getRoomType().getId())
                .roomTypeName(b.getRoomType().getName())
                .guestId(g.getId())
                .guestName(((g.getFirstName() == null ? "" : g.getFirstName()) + " "
                        + (g.getLastName() == null ? "" : g.getLastName())).trim())
                .quantity(b.getQuantity())
                .checkIn(b.getCheckIn())
                .checkOut(b.getCheckOut())
                .guests(b.getGuests())
                .paymentMethod(b.getPaymentMethod())
                .totalPrice(b.getTotalPrice())
                .status(b.getStatus())
                .build();
    }
}
