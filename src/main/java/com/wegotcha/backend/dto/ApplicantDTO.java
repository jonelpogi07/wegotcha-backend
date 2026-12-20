package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class ApplicantDTO extends UserSummaryDTO {
    private java.util.List<String> skills;
}