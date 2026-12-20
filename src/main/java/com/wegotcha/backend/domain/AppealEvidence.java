package com.wegotcha.backend.domain;

import jakarta.persistence.Embeddable;
import lombok.*;

@Embeddable
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AppealEvidence {
    private String id;
    private String name;
    private String type;
    private Long size;
@jakarta.persistence.Column(columnDefinition = "TEXT")
private String url;
}