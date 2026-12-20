package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "admin_actions", indexes = {
        @Index(name = "idx_admin_actions_created", columnList = "created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AdminAction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 200)
    private String actor;
    @Column(nullable = false, length = 80)
    private String action;
    @Column(length = 40)
    private String targetType;
    private Long targetId;
    @Column(length = 2000)
    private String details;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
}
