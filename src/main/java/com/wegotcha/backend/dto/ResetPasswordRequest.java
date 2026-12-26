package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(@Email @NotBlank @Size(max = 255) String email,
                                   @NotBlank @Size(max = 20) String code,
                                   @NotBlank @Size(min = 8, max = 100) String password) {}
