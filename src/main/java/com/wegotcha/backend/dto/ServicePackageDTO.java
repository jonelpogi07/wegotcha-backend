package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ServicePackageDTO {
    private Long id;
    private Long providerId;
    private String name;
    private String description;
    private String image;
    private Double rate;
    private String estimatedDuration;
    private Boolean isActive;
    private Integer sortOrder;
}
