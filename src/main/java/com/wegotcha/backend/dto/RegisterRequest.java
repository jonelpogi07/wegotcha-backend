package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class RegisterRequest {
    @Email @NotBlank private String email;
    @NotBlank @Size(min = 8, max = 100) private String password;
    @NotBlank @Size(max = 50) private String firstName;
    @NotBlank @Size(max = 50) private String lastName;
    @Pattern(regexp = "^(09\\d{9}|\\+639\\d{9})$", message = "Phone number must be in format 09XXXXXXXXX or +639XXXXXXXXX")
    private String phone;
    @Size(max = 100) private String barangay;
    @Size(max = 100) private String city;
    /** The user ticked "I am 18 or older"; the ID check confirms it for anyone who earns. */
    private Boolean adult;
    /** Sent by older apps instead of adult; never saved. */
    private java.time.LocalDate birthDate;
    /** Checked in the controller so a missing or stale version returns 400 with a clear message. */
    @Size(max = 32) private String acceptedTermsVersion;
    /** From POST /auth/email-code. Checked in the controller so an old app gets a clear message. */
    @Size(max = 20) private String emailCode;
}
