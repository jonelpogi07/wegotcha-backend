package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CodeRequest(@NotBlank @Size(max = 40) String code) {}
