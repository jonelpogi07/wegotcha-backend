package com.wegotcha.backend.dto;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class RoomTypeRequest {
    @NotBlank @Size(max = 120) private String name;
    @Size(max = 2000) private String description;
    @Size(max = 20) private List<@Size(max = 1000) String> photos;
    @NotNull @DecimalMin(value = "0.0", inclusive = false) private Double pricePerNight;
    @NotNull @Min(1) private Integer maxGuests;
    @NotNull @Min(1) private Integer unitCount;
    private Boolean isActive;
}
