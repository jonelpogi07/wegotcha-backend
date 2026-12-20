package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.*;

import java.time.LocalDateTime;

public record PartnerRiderDTO(Long id, Long userId, String userName, String avatarUrl, PartnerRiderStatus status,
                              String validIdUrl, RiderVehicleType vehicleType, String plateNumber,
                              String gcashAccountName, String gcashNumber, String gcashQrUrl, boolean isAvailable,
                              Double lastLat, Double lastLng, LocalDateTime locationUpdatedAt, String adminNote,
                              LocalDateTime createdAt) {
    public static PartnerRiderDTO from(PartnerRider r) {
        User u = r.getUser();
        String name = ((u.getFirstName() == null ? "" : u.getFirstName()) + " "
                + (u.getLastName() == null ? "" : u.getLastName())).trim();
        return new PartnerRiderDTO(r.getId(), u.getId(), name, u.getProfileImage(), r.getStatus(), r.getValidIdUrl(),
                r.getVehicleType(), r.getPlateNumber(), r.getGcashAccountName(), r.getGcashNumber(), r.getGcashQrUrl(),
                Boolean.TRUE.equals(r.getIsAvailable()), r.getLastLat(), r.getLastLng(), r.getLocationUpdatedAt(),
                r.getAdminNote(), r.getCreatedAt());
    }
}
