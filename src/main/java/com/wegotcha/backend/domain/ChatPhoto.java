package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/** One photo sent in chat. Reserved before the upload; {@code messageId} is set once the message is saved. */
@Entity
@Table(name = "chat_photos",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_chat_photos_user_key", columnNames = {"user_id", "client_key"}),
                @UniqueConstraint(name = "uk_chat_photos_public_id", columnNames = "public_id")
        },
        indexes = {
                @Index(name = "idx_chat_photos_created", columnList = "created_at"),
                @Index(name = "idx_chat_photos_thread", columnList = "thread_id")
        })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChatPhoto {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long messageId;
    @Column(nullable = false)
    private Long threadId;
    /** Who really typed it, also for staff answering as the owner. */
    @Column(nullable = false)
    private Long userId;
    @Column(nullable = false, length = 64)
    private String clientKey;
    @Column(nullable = false)
    private String publicId;
    @Column(length = 500)
    private String url;
    @Column(nullable = false)
    private LocalDateTime createdAt;
    private LocalDateTime deletedAt;
}
