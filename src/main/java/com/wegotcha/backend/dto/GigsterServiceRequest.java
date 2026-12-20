package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class GigsterServiceRequest {
    @NotBlank private String name;
    @NotNull private com.wegotcha.backend.domain.JobCategory skill;
    private String description;
    private String image;
    @NotNull @Positive private Double rate;
    private String estimatedDuration;
    private Boolean isActive;
    private Integer sortOrder;
}
