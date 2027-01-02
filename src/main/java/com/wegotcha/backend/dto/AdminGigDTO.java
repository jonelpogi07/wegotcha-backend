package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.ApplicationStatus;
import lombok.*;

/**
 * Admin view of a gig, including poster and assigned-gigster details for moderation.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class AdminGigDTO extends JobPostDTO {
    /** NOT_FINISHED, HAPPENED_DISPUTE or SUSPENDED while an admin must decide, else null. */
    private String flagReason;
    private java.time.LocalDateTime flaggedAt;
    private String posterName;
    private String posterEmail;
    private String posterPhone;
    private Boolean posterEnabled;
    private String assignedGigsterName;
    private String assignedGigsterEmail;
    private String assignedGigsterPhone;
    private ApplicationStatus assignedApplicationStatus;
}