package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "push_subscriptions")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PushSubscription {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id")
    private User user;
    @Column(length = 1000, unique = true)
    private String endpoint;
    private String p256dh;
    private String auth;
    /** "tl" for Tagalog; null means English. */
    @Column(length = 2)
    private String lang;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
}
