package com.wegotcha.backend.dto;

import lombok.*;


@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ResolveReportRequest {
    /** Resolution action: REFUND, REJECT, or RESOLVE for a chat report. */
    private String action;
    private String note;
    /** Target reports only: also suspend the reported user. */
    private Boolean disableTarget;
}