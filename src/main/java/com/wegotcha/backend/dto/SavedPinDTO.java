package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.SavedPin;

public record SavedPinDTO(Long id, String name, Double lat, Double lng) {
    public static SavedPinDTO from(SavedPin p) {
        return new SavedPinDTO(p.getId(), p.getName(), p.getLat(), p.getLng());
    }
}
