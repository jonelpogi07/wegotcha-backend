package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class AdminCatalogItemDTO {
    private Long id;
    private String name;
    private String description;
    private String image;
    private Double price;
    private Boolean available;
    private String estimatedDuration;
}
