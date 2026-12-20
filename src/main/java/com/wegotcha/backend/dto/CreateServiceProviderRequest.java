package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.ServiceCategory;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreateServiceProviderRequest {
    @NotBlank @Size(max = 120) private String name;
    @Size(max = 2000) private String bio;
    @Size(max = 1000) private String thumbnailImage;
    @NotNull private ServiceCategory category;
    @NotBlank @Size(max = 120) private String barangay;
    @NotBlank @Size(max = 120) private String city;
    private Boolean isAvailable;
    @Size(max = 120) private String responseTimeEstimate;
    @DecimalMin("0.0") private Double startingRate;
    private Double lat;
    private Double lng;
}
