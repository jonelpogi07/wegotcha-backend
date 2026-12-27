package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.Review;
import lombok.*;

import java.time.LocalDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReviewDTO {
    private Long id;
    private Review.WorkType workType;
    private Long workId;
    private UserSummaryDTO reviewer;
    private Long revieweeId;
    private Integer rating;
    private String comment;
    private java.util.List<String> photos;
    private LocalDateTime createdAt;
}