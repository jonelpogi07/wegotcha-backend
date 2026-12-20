package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CreateTargetReportRequest {
    /** USER_REPORT or LISTING_REPORT. Derived from the target when omitted. */
    private String type;
    private Long targetUserId;
    /** GIG, MERCHANT, SERVICE or PROPERTY. Listing reports only. */
    private String targetKind;
    private Long targetId;
    @NotBlank
    @Size(max = 80)
    private String reason;
    @Size(max = 300)
    private String note;
}
