package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class GigsterServiceDTO {
    private Long id;
    private Long gigsterId;
    private String name;
    private com.wegotcha.backend.domain.JobCategory skill;
    private String description;
    private String image;
    private Double rate;
    private String estimatedDuration;
    private Boolean isActive;
    private Integer sortOrder;
}
