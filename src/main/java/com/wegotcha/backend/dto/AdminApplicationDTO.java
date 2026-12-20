package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.CompensationType;
import com.wegotcha.backend.domain.JobStatus;
import lombok.*;

import java.time.LocalDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AdminApplicationDTO {
    private Long id;
    private Long gigId;
    private String gigTitle;
    private String barangay;
    private String city;
    private Double gigAmount;
    private CompensationType compensationType;
    private JobStatus gigStatus;
    private Long applicantId;
    private String applicantName;
    private String applicantEmail;
    private Long posterId;
    private String posterName;
    private String posterEmail;
    private ApplicationStatus status;
    private LocalDateTime createdAt;
}
