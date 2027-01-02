package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class JobPostDTO {
    private Long id;
    private String title;
    private String description;
    private JobCategory category;
    private CompensationType compensationType;
    private Double amount;
    private List<PaymentMethod> paymentMethods;
    private String barangay;
    private String city;
    private String landmark;
    private JobTiming timing;
    private LocalDateTime scheduledAt;
    private String estimatedDuration;
    private JobStatus status;
    private UserSummaryDTO poster;
    private Integer applicantCount;
    private Long acceptedApplicationId;
    private List<String> images;
    private CardColor cardColor;
    private CardDesign cardDesign;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Boolean isNegotiable;
    private Boolean reportedByMe;
    private GigSourceType sourceType;
    private GigVisibility visibility;
    private Long targetProviderId;
    private Long targetGigsterId;
    private List<OrderItem> orderItems;
    private Double itemSubtotal;
    private Double serviceFee;
    /** Provider service jobs: saved service fee percent, peso amount, and amount + fee for the client. */
    private Integer platformFeePercent;
    private Double platformFee;
    private Double clientTotal;
    private Boolean isScreened;
    private Integer screeningUnlockCost;
    private Integer screeningFeePaid;
    private LocalDateTime screeningUnlockedAt;
    /** Gig pin. Returned only to people who may see pins. */
    private PinDTO location;
    /** Whole km from the viewer's home pin, measured to a coarse grid square, never to the exact pin. */
    private Double distanceKm;
    /** False when the poster said the work has no fixed place. */
    private Boolean hasPlace;
    /** The booked provider or gigster declined this direct booking. */
    private java.time.LocalDateTime declinedAt;
    /** The hired gigster or provider entered the client's arrival code. */
    private LocalDateTime arrivedAt;
    private LocalDateTime notFinishedAt;
    /** The worker said it is done; the client has 24 hours from here to object. */
    private LocalDateTime workerDoneAt;
    private Double hoursWorked;
    /** The worker said "done" at least once, so the client can no longer cancel. */
    private Boolean saidDoneBefore;
    /** An admin is deciding about this gig; nobody else can close or leave it. */
    private Boolean adminChecking;
    /** The arrival code was never used, so both people are asked if the gig happened. */
    private Boolean happenedAsked;
    private Boolean workerSaysHappened;
    private Boolean clientSaysHappened;
    /** The start passed without the code being used: leaving now needs a reason. */
    private Boolean startedUnused;
    /** The worker may say "I was not paid", or already did. */
    private Boolean canReportNotPaid;
    private Boolean notPaidReported;
    private LocalDateTime cancelledAt;
    private Boolean cancelledByClient;
    /** Poster only: STILL_NEEDED (closes 24 hours after we asked) or NO_APPLICANTS. */
    private String ownerPrompt;
    /** Direct bookings in the viewer's own lists; null elsewhere. */
    private BookedDTO booked;
}
