package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.Role;
import lombok.*;

import java.time.LocalDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AdminUserDTO {
    private Long id;
    private String email;
    private String firstName;
    private String lastName;
    private String fullName;
    /** Compare with the ID-checked name before trusting a payment dispute. */
    private String gcashAccountName;
    private Role role;
    private String barangay;
    private String city;
    private String profileImage;
    private Integer gigCoins;
    private Integer completedGigs;
    private Double ratingAverage;
    private Boolean enabled;
    private Boolean isMerchant;
    private Boolean isServiceProvider;
    private LocalDateTime createdAt;
}