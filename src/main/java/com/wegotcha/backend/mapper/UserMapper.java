package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.UserDTO;
import com.wegotcha.backend.dto.UserSummaryDTO;

public final class UserMapper {
    private UserMapper() {}

    public static UserDTO toDto(User u) {
        UserDTO d = new UserDTO();
        d.setId(u.getId());
        d.setEmail(u.getEmail());
        d.setFirstName(u.getFirstName());
        d.setLastName(u.getLastName());
        d.setPhone(u.getPhone());
        d.setBarangay(u.getBarangay());
        d.setCity(u.getCity());
        d.setProfileImage(u.getProfileImage());
        d.setBio(u.getBio());
        d.setRole(u.getRole());
        d.setEnabled(u.getEnabled() != null ? u.getEnabled() : Boolean.TRUE);
        d.setGigCoins(u.getGigCoins() != null ? u.getGigCoins() : 0);
        d.setCreatedAt(u.getCreatedAt());
        d.setViberNumber(u.getViberNumber());
        d.setWhatsappNumber(u.getWhatsappNumber());
        d.setMessengerUsername(u.getMessengerUsername());
        d.setTelegram(u.getTelegram());
        d.setRateType(u.getRateType());
        d.setAvailableDays(u.getAvailableDays());
        d.setCompletedGigs(u.getCompletedGigs());
        d.setRatingAverage(u.getRatingAverage() != null ? u.getRatingAverage() : 0.0);
        d.setRatingCount(u.getRatingCount() != null ? u.getRatingCount() : 0);
        d.setIsNegotiable(u.getIsNegotiable());
        d.setPhoneVerified(u.getPhoneVerified());
        d.setIdVerified(u.getIdVerifiedAt() != null);
        d.setHasPassword(u.getHasPassword());
        d.setShowActive(u.getShowActive());
        d.setAcceptedTermsVersion(u.getAcceptedTermsVersion());
        return d;
    }

    public static UserSummaryDTO toSummary(User u) {
        return UserSummaryDTO.builder()
            .id(u.getId())
            .fullName(((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim())
            .avatarUrl(u.getProfileImage())
            .barangay(u.getBarangay())
            .city(u.getCity())
            .phoneVerified(Boolean.TRUE.equals(u.getPhoneVerified()))
            .idVerified(u.getIdVerifiedAt() != null)
            .ratingAverage(u.getRatingAverage() != null ? u.getRatingAverage() : 0.0)
            .ratingCount(u.getRatingCount() != null ? u.getRatingCount() : 0)
            .completedGigs(u.getCompletedGigs() != null ? u.getCompletedGigs() : 0)
            .isNegotiable(u.getIsNegotiable())
            .availableDays(u.getAvailableDays())
            .rateType(u.getRateType())
            .build();
    }
}