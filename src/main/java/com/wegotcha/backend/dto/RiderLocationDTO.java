package com.wegotcha.backend.dto;

import java.time.LocalDateTime;

public record RiderLocationDTO(double lat, double lng, LocalDateTime updatedAt) {}
