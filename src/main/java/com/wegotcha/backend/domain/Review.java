package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.LocalDateTime;
import java.util.List;

@Entity
@Table(name = "reviews", indexes = {
        @Index(name = "idx_rev_reviewee", columnList = "reviewee_id"),
        @Index(name = "idx_rev_work", columnList = "work_type, work_id"),
        @Index(name = "idx_rev_reviewer_work", columnList = "reviewer_id, work_type, work_id")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Review {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** STANDARD | INVITE | DIRECT_BOOKING — which flow produced this work item. */
    @Enumerated(EnumType.STRING)
    @Column(name = "work_type", length = 20, nullable = false)
    private WorkType workType;
    /** The job_post id for STANDARD gigs; the application id for INVITE; the job_post id for DIRECT_BOOKING. */
    @Column(name = "work_id", nullable = false)
    private Long workId;
    @ManyToOne
    private User reviewer;
    private Long revieweeId;
    private Integer rating;
    @Column(length = 2000)
    private String comment;
    /** Up to a few extra pictures; an array column, so lists of people do not ask the database once per row. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]")
    private List<String> photos;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();

    public enum WorkType { STANDARD, INVITE, DIRECT_BOOKING, STAY, MERCHANT_DELIVERY, MERCHANT_STORE }
}