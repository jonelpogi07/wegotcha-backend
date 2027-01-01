package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "device_push_tokens")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DevicePushToken {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id")
    private User user;
    @Column(length = 200, unique = true)
    private String token;
    @Column(length = 10)
    private String platform;
    /** "tl" for Tagalog; null means English. */
    @Column(length = 2)
    private String lang;
    /** This app can draw the delivery progress bar. */
    @Column(nullable = false)
    private boolean progress;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime lastSeenAt = ManilaTime.now();
}
