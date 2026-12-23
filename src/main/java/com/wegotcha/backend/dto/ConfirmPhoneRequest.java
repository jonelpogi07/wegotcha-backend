package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConfirmPhoneRequest(@NotBlank @Size(max = 20) String code) {}
