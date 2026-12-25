package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.PropertyType;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalTime;
import java.util.List;

@Getter
@Setter
public class CreatePropertyRequest {
    @NotBlank @Size(max = 120) private String name;
    @NotNull private PropertyType type;
    @Size(max = 2000) private String description;
    @Size(max = 1000) private String thumbnailImage;
    @Size(max = 20) private List<@Size(max = 1000) String> photos;
    @NotBlank @Size(max = 120) private String barangay;
    @NotBlank @Size(max = 120) private String city;
    private Double lat;
    private Double lng;
    private LocalTime checkInTime;
    private LocalTime checkOutTime;
    /** 0, 20, 30 or 50. Omitted keeps the stored value. */
    private Integer downpaymentPercent;
}
