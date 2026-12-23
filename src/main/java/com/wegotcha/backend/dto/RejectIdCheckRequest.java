package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectIdCheckRequest(@NotBlank(message = "A reason is required") @Size(max = 300) String reason) {}
