package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.ReportStatus;
import com.wegotcha.backend.domain.ReportType;
import lombok.*;

import java.time.LocalDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReportDTO {
    private Long id;
    private Long reporterId;
    private Long targetUserId;
    private Long jobId;
    private Long applicationId;
    private ReportType type;
    private String targetKind;
    private Long targetId;
    private String reason;
    private String note;
    private ReportStatus status;
    private LocalDateTime reportedAt;
    private LocalDateTime appealDeadline;
    private String appealReason;
    private LocalDateTime appealedAt;
    private Boolean refunded;
    private LocalDateTime refundedAt;
}