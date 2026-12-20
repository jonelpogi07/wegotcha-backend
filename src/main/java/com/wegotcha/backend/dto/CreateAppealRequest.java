package com.wegotcha.backend.dto;

import lombok.*;

import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CreateAppealRequest {
    @jakarta.validation.constraints.NotBlank(message = "An appeal reason is required.")
    @jakarta.validation.constraints.Size(max = 500)
    private String reason;
    private List<AppealEvidenceDTO> evidence;
}