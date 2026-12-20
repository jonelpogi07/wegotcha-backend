package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PinDTO {
    private Double lat;
    private Double lng;
    @Size(max = 255) private String label;
    @Size(max = 100) private String barangay;
    @Size(max = 100) private String city;

    public PinDTO(Double lat, Double lng, String label) {
        this(lat, lng, label, null, null);
    }
}
