package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.ApplicationStatus;
import lombok.*;

import java.time.LocalDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ApplicationDTO {
    private Long id;
    private Long jobId;
    private JobPostDTO job;
    private ApplicantDTO applicant;
    private String pitch;
    private Double quoteAmount;
    private ApplicationStatus status;
    private ContactInfoDTO applicantContact;
    private ContactInfoDTO posterContact;
    private LocalDateTime createdAt;
    private Boolean reportedByMe;
    /** Price negotiation: quoteAmount is the price currently on the table, offerBy who proposed it. */
    private com.wegotcha.backend.domain.OfferEntry.Party offerBy;
    private com.wegotcha.backend.domain.OfferStatus offerStatus;
    private Integer offerRound;
    private Integer maxOfferRounds;
    /** Send back with accept/counter/withdraw so a stale screen cannot act on an older price. */
    private Integer activeOfferId;
    private java.util.List<com.wegotcha.backend.domain.OfferEntry> offerHistory;
}