package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeviceLoginRequest(@NotBlank @Size(max = 100) String key) {}
