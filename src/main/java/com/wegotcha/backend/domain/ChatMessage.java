package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "chat_messages", indexes = {
        @Index(name = "idx_cm_thread", columnList = "thread_id"),
        @Index(name = "idx_cm_created", columnList = "created_at")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChatMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long threadId;
    @ManyToOne(optional = true)
    @JoinColumn(name = "sender_id")
    private User sender;
    @Column(length = 2000)
    private String body;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    private LocalDateTime readAt;
    /** Staff reply under the owner's name (sender); this is who really typed it. */
    private Long sentById;
    /** "text" for normal messages, or "report" / "appeal" / "system" for notification cards. */
    private String type;
    /** JSON payload for report/appeal/system notification cards. */
    @Column(length = 4000)
    private String data;
}