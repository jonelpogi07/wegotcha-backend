package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record SavePhoneRequest(
        @NotBlank(message = "Enter your mobile number")
        @Pattern(regexp = "^(09\\d{9}|\\+639\\d{9})$", message = "Phone number must be in format 09XXXXXXXXX or +639XXXXXXXXX")
        String phone) {}
