package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@EntityListeners(com.wegotcha.backend.service.AdminAlerts.class)
@Table(name = "reports", indexes = {
        @Index(name = "idx_report_reporter", columnList = "reporter_id"),
        @Index(name = "idx_report_target", columnList = "target_user_id"),
        @Index(name = "idx_report_job", columnList = "job_id"),
        @Index(name = "idx_report_app", columnList = "application_id"),
        @Index(name = "idx_report_status", columnList = "status"),
        @Index(name = "idx_report_chat_thread", columnList = "type,reporter_id,chat_thread_id,target_user_id,status")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Report {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne
    private User reporter;
    @ManyToOne
    private User targetUser;
    @ManyToOne
    private JobPost job;
    @ManyToOne
    private Application application;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private ReportType type = ReportType.GIG_REPORT;
    /** Target listing kind for LISTING_REPORT: GIG, MERCHANT, SERVICE or PROPERTY. Null otherwise. */
    private String targetKind;
    /** Id of the reported listing. Null for user, gig and chat reports. */
    private Long targetId;
    private Long chatThreadId;
    @Column(columnDefinition = "text")
    private String chatSnapshot;
    /** Links of the photos among the messages in the snapshot. */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]")
    private java.util.List<String> chatPhotos;
    private String reason;
    @Column(length = 500)
    private String note;
    private String adminNote;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private ReportStatus status = ReportStatus.PENDING;
    @Builder.Default
    private LocalDateTime reportedAt = ManilaTime.now();
    private LocalDateTime appealDeadline;
    private LocalDateTime appealedAt;
    @Builder.Default
    private Boolean refunded = false;
    private LocalDateTime refundedAt;
}