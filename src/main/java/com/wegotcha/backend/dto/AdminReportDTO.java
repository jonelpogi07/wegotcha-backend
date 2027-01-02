package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.AppealStatus;
import com.wegotcha.backend.domain.ReportStatus;
import com.wegotcha.backend.domain.ReportType;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AdminReportDTO {
    private Long id;
    private Long reporterId;
    private String reporterName;
    private Long targetUserId;
    private String targetName;
    /** The reported user's Partner Rider record, when they have one (order reports). */
    private Long riderId;
    private Long jobId;
    private String jobTitle;
    private Long applicationId;
    private ReportType type;
    /** USER_REPORT / LISTING_REPORT target, shown in the Reports tab. */
    private String targetKind;
    private Long targetId;
    private Long chatThreadId;
    private String chatSnapshot;
    /** Links of the reported photos that still exist. */
    private List<String> chatPhotos;
    private String reason;
    private String note;
    private String adminNote;
    private ReportStatus status;
    private LocalDateTime reportedAt;
    private LocalDateTime appealDeadline;
    private LocalDateTime appealedAt;
    private String appealReason;
    private AppealStatus appealStatus;
    private List<AppealEvidenceDTO> appealEvidences;
    private Boolean refunded;
    private LocalDateTime refundedAt;
}