package com.wegotcha.backend.dto;

import jakarta.validation.constraints.*;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateReviewRequest {
    @NotNull @Min(1) @Max(5) private Integer rating;
    @Size(max = 2000) private String comment;
    /** Null from older apps. */
    private java.util.List<String> photos;
}