package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.GigsterRateType;
import com.wegotcha.backend.domain.Role;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserDTO {
    private Long id;
    private String email;
    private String firstName;
    private String lastName;
    private String phone;
    private String barangay;
    private String city;
    private String profileImage;
    private String bio;
    private Role role;
    private Boolean enabled;
    private Integer gigCoins;
    /** Only in the user's own record: fees the balance could not cover. New GigCoins pay them first. */
    private Long owedGigCoins;
    private LocalDateTime createdAt;
    private String viberNumber;
    private String whatsappNumber;
    private String messengerUsername;
    private String telegram;
    private GigsterRateType rateType;
    private List<String> skills;
    private List<String> availableDays;
    private Integer completedGigs;
    private Double ratingAverage;
    private Integer ratingCount;
    private Boolean isNegotiable;
    private Boolean phoneVerified;
    /** True or false only; the ID itself is never sent. */
    private Boolean idVerified;
    /** False when they joined with Google and have not set a password. */
    private Boolean hasPassword;
    private Boolean showActive;
    /** Legal version the user accepted; the client compares it with LEGAL_VERSION. */
    private String acceptedTermsVersion;
    // Only populated on /users/me responses; never on public profiles.
    private Double homeLat;
    private Double homeLng;
    private String gcashAccountName;
    private String gcashNumber;
    private String gcashQrUrl;
}