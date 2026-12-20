package com.wegotcha.backend.dto;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MerchantProductRequest {
    @NotBlank @Size(max = 120) private String name;
    @Size(max = 1000) private String description;
    @Size(max = 1000) private String image;
    @NotNull @DecimalMin("0.01") private Double price;
    private Boolean inStock;
    @Min(0) private Integer sortOrder;
}
