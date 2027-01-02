package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/** One gig, profile or review photo upload, or (OTHER) a listing photo of a deleted account that must go. Reserved before the upload; {@code url} is set once the photo is there. */
@Entity
@Table(name = "photo_uploads",
        uniqueConstraints = @UniqueConstraint(name = "uk_photo_uploads_public_id", columnNames = "public_id"),
        indexes = {
                @Index(name = "idx_photo_uploads_user", columnList = "user_id, kind, created_at"),
                @Index(name = "idx_photo_uploads_url", columnList = "url")
        })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PhotoUpload {
    public enum Kind { GIG, PROFILE, REVIEW, OTHER }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long userId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;
    @Column(nullable = false)
    private String publicId;
    @Column(length = 500)
    private String url;
    @Column(nullable = false)
    private LocalDateTime createdAt;
    private LocalDateTime deletedAt;
}
