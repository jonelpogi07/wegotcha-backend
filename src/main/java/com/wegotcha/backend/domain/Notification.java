package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "notifications")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Notification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id")
    private User user;
    /** The person behind it, for their photo. Null for messages from wegotcha itself. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private User actor;
    /** A {@link NotificationType} name. */
    private String type;
    @Column(length = 200)
    private String title;
    @Column(length = 1000)
    private String body;
    /** In-app path to open on tap. */
    @Column(length = 500)
    private String link;
    /** Dedupe key, unique per user when not null. */
    @Column(length = 200)
    private String eventKey;
    private LocalDateTime readAt;
    /** How many gigs one nearby alert stands for; null means one. */
    private Integer groupCount;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
}
