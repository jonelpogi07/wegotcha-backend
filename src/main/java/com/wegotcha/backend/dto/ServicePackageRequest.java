package com.wegotcha.backend.dto;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ServicePackageRequest {
    @NotBlank @Size(max = 120) private String name;
    @Size(max = 1000) private String description;
    @Size(max = 1000) private String image;
    @NotNull @DecimalMin("0.01") private Double rate;
    @Size(max = 120) private String estimatedDuration;
    private Boolean isActive;
    @Min(0) private Integer sortOrder;
}
