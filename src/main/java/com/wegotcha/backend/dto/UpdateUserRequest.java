package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.GigsterRateType;
import jakarta.validation.constraints.Null;
import lombok.*;

import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class UpdateUserRequest {
    @Null(message = "Phone number is immutable")
    private String phone;
    private String firstName;
    private String lastName;
    private String barangay;
    private String city;
    private String profileImage;
    private String bio;
    /** Contacts for an accepted gig. Empty removes one; missing leaves it as it is. */
    private String viberNumber;
    private String whatsappNumber;
    private String messengerUsername;
    private String telegram;
    private List<String> availableDays;
    private GigsterRateType rateType;
    private Boolean isNegotiable;
    private Boolean showActive;
}