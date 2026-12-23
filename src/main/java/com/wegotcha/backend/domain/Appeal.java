package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.List;

@Entity
@EntityListeners(com.wegotcha.backend.service.AdminAlerts.class)
@Table(name = "appeals", indexes = {
        @Index(name = "idx_appeal_report", columnList = "report_id"),
        @Index(name = "idx_appeal_appellant", columnList = "appellant_id"),
        @Index(name = "idx_appeal_status", columnList = "status")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Appeal {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne
    private Report report;
    @ManyToOne
    private User appellant;
    @Column(length = 2000)
    private String reason;
    @ElementCollection
    @CollectionTable(name = "appeal_evidence", joinColumns = @JoinColumn(name = "appeal_id"))
    private List<AppealEvidence> evidence;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private AppealStatus status = AppealStatus.PENDING;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    private LocalDateTime reviewedAt;
}