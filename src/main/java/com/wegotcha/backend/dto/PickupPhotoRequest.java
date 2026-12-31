package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PickupPhotoRequest(@NotBlank @Size(max = 1000) String photoUrl) {}
