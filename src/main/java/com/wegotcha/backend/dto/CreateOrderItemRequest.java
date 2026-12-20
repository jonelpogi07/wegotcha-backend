package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreateOrderItemRequest {
    @NotNull private Long productId;
    @NotNull @Min(1) private Integer quantity;
    @Size(max = 200) private String notes;
}
