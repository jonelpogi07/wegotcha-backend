package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.ApplicationStatus;
import lombok.*;

import java.time.LocalDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChatThreadDTO {
    private Long id;
    private Long jobId;
    private String jobTitle;
    private JobStatus jobStatus;
    private Long applicationId;
    private ApplicationStatus applicationStatus;
    private Long posterId;
    private UserSummaryDTO otherUser;
    private String lastMessage;
    private LocalDateTime lastMessageAt;
    private Integer unreadCount;
    private LocalDateTime updatedAt;
    private Boolean hasReportNotice;
    // False while the thread holds only legacy automated rows; the Inbox hides such threads.
    private Boolean hasConversation;
    // Set (to when it closed) once the conversation is read-only, 6 h after its work ended; else null.
    private LocalDateTime closedAt;
    // True when the caller answers for the business owner; reporting the customer stays with the owner.
    private Boolean asStaff;
    // True for a chat about booking a provider or a gigster; false for a posted gig; null for stays and orders.
    private Boolean serviceBooking;
}