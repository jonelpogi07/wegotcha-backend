package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "job_posts", indexes = {
        @Index(name = "idx_job_status", columnList = "status"),
        @Index(name = "idx_job_poster", columnList = "poster_id"),
        @Index(name = "idx_job_barangay_city", columnList = "barangay,city")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class JobPost {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String title;
    @Column(length = 2000)
    private String description;
    @Enumerated(EnumType.STRING)
    private JobCategory category;
    @Enumerated(EnumType.STRING)
    private CompensationType compensationType;
    private Double amount;
    @ElementCollection
    @Enumerated(EnumType.STRING)
    private List<PaymentMethod> paymentMethods;
    private String barangay;
    private String city;
    private String landmark;
    /** Map pin of the gig. Null on old gigs that only have barangay text. */
    private Double locationLat;
    private Double locationLng;
    @Enumerated(EnumType.STRING)
    private JobTiming timing;
    private LocalDateTime scheduledAt;
    private String estimatedDuration;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private JobStatus status = JobStatus.OPEN;
    @ManyToOne
    private User poster;
    @Builder.Default
    private Integer applicantCount = 0;
    private Long acceptedApplicationId;
    @ElementCollection
    @OrderColumn(name = "image_order")
    @jakarta.persistence.Column(columnDefinition = "TEXT")
    private List<String> images;
    /** Shown behind the title when there is no photo. Null: the clients use the category's color. */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private CardColor cardColor;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private CardDesign cardDesign;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
    private Boolean isNegotiable;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private GigSourceType sourceType = GigSourceType.STANDARD;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private GigVisibility visibility = GigVisibility.PUBLIC;
    private Long targetProviderId;
    /** Set on a direct booking made from a gigster's service list. */
    private Long targetGigsterId;
    @ElementCollection
    @CollectionTable(name = "job_order_items", joinColumns = @JoinColumn(name = "job_id"))
    @Builder.Default
    private List<OrderItem> orderItems = new java.util.ArrayList<>();
    @Builder.Default
    private Double itemSubtotal = 0.0;
    @Builder.Default
    private Double serviceFee = 0.0;
    /** Provider service jobs only: saved service fee percent and peso amount. */
    private Integer platformFeePercent;
    @Builder.Default
    private Double platformFee = 0.0;
    private Long reportId;
    private LocalDateTime reportedAt;
    private LocalDateTime appealDeadline;
    private Boolean gigCoinRefunded;
    private LocalDateTime refundedAt;
    /** The hired gigster or provider entered the client's code: both were there, so no-show reports are closed. */
    private LocalDateTime arrivedAt;

    /** The booked provider or gigster said no, which cancelled this direct booking. */
    private LocalDateTime declinedAt;
    @Builder.Default
    private Boolean gigCoinCompletionProcessed = false;
    /** GigCoins actually charged to post this gig, used to refund the exact amount on cancellation. */
    private Integer gigPostCost;
    @Column(name = "is_screened", nullable = false, columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean isScreened = false;
    @Column(name = "screening_unlocked_at")
    private LocalDateTime screeningUnlockedAt;
    @Column(name = "screening_fee_paid")
    private Integer screeningFeePaid;
    /** GigCoins the worker pays on completion, saved when they are hired so a later change by the admin does not touch it. */
    private Integer gigsterFee;
    /** The percent behind gigsterFee, kept for hourly gigs: their full fee is known only when the hours are. */
    private Integer gigsterFeePercent;
    /** The client said the work is not finished yet; the days before it closes by itself count from here. */
    private LocalDateTime notFinishedAt;
    /** The worker said the work is done. It completes 24 hours later unless the client objects, which empties this. */
    private LocalDateTime workerDoneAt;
    /** Hourly gigs: the hours given when the work was done. Such a gig does not complete without them. */
    private Double hoursWorked;
    /** Both people were asked to write the missing hours; a day later an admin gets the gig. */
    private LocalDateTime hoursAskedAt;
    /** The worker reported that the client did not pay. Once per gig. */
    private LocalDateTime notPaidReportedAt;
    /** The first time the worker said the work is done; never emptied. From here the client can no longer cancel. */
    private LocalDateTime firstDoneAt;
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer notFinishedCount = 0;

    /** An admin must decide on this gig; it does not close by itself until then. The reason stays on record. */
    private LocalDateTime flaggedAt;
    @Column(length = 40)
    private String flagReason;
    /** The arrival code was never used: how often both people were asked if the gig happened, and when last. */
    @Column(nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer happenedAsks = 0;
    private LocalDateTime happenedAskedAt;
    private Boolean workerSaysHappened;
    private Boolean clientSaysHappened;
    /** The first "yes, it happened". The other person has 24 hours from here to say no. */
    private LocalDateTime saidHappenedAt;
    /** The gig closed without the code being used and without a yes. */
    private LocalDateTime codeUnusedAt;

    public static final String NOT_FINISHED = "NOT_FINISHED", HAPPENED_DISPUTE = "HAPPENED_DISPUTE", SUSPENDED = "SUSPENDED", HOURS_CHECK = "HOURS_CHECK";
    public static final int NOT_PAID_DAYS = 7;

    public boolean hoursMissing() { return compensationType == CompensationType.HOURLY && hoursWorked == null; }

    /** The start passed and nobody used the arrival code. Work without a start time counts from our first question about it. */
    public boolean startedUnused() {
        return status == JobStatus.IN_PROGRESS && arrivedAt == null
            && (happenedAsks > 0 || (scheduledAt != null && !scheduledAt.isAfter(ManilaTime.now())));
    }

    public boolean notPaidReportable() {
        return notPaidReportedAt == null && ((status == JobStatus.IN_PROGRESS && workerDoneAt != null)
            || (status == JobStatus.COMPLETED && completedAt != null && completedAt.isAfter(ManilaTime.now().minusDays(NOT_PAID_DAYS))));
    }

    public void flag(String reason) {
        flaggedAt = ManilaTime.now();
        flagReason = reason;
    }

    /** Someone said it happened, or an admin is deciding: nobody can walk away from it now. */
    public boolean waitsForAnswer() {
        return status == JobStatus.IN_PROGRESS && (saidHappenedAt != null || flaggedAt != null);
    }

    /** Set when the gig ends. Empty on gigs that ended before these were saved. */
    private LocalDateTime completedAt;
    private LocalDateTime cancelledAt;
    /** The client or the worker who cancelled hired work. Empty when the system or an admin did. */
    private Long cancelledById;

    /** The poster last said this gig is still needed. */
    private LocalDateTime stillOpenAt;
    /** "Still need help?" was sent and not answered yet. */
    private LocalDateTime stillOpenAskedAt;
    /** "No applicants yet" was sent; it goes out once per gig. */
    private LocalDateTime noApplicantsAt;

    /** The poster still wants this gig: the clock starts again. */
    public void keepOpen() {
        stillOpenAt = ManilaTime.now();
        stillOpenAskedAt = null;
    }

    /** Every way a gig ends goes through here, so its end time is saved once and no admin mark stays behind. */
    public void setStatus(JobStatus next) {
        if (next == JobStatus.COMPLETED || next == JobStatus.CANCELLED) flaggedAt = null;
        if (next != status) {
            if (next == JobStatus.COMPLETED) completedAt = ManilaTime.now();
            if (next == JobStatus.CANCELLED) cancelledAt = ManilaTime.now();
        }
        status = next;
    }

    @PostLoad
    @PrePersist
    @PreUpdate
    private void applyCatalogDefaults() {
        if (sourceType == null) sourceType = GigSourceType.STANDARD;
        if (visibility == null) visibility = GigVisibility.PUBLIC;
        if (orderItems == null) orderItems = new java.util.ArrayList<>();
        if (itemSubtotal == null) itemSubtotal = 0.0;
        if (serviceFee == null) serviceFee = 0.0;
        if (gigCoinCompletionProcessed == null) gigCoinCompletionProcessed = false;
        if (isScreened == null) isScreened = false;
    }
}