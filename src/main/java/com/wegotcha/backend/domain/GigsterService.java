package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "gigster_services", indexes = {
        @Index(name = "idx_gigster_service_owner", columnList = "owner_id"),
        @Index(name = "idx_gigster_service_active", columnList = "is_active")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GigsterService {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User owner;
    @Column(nullable = false, length = 120)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private JobCategory skill;
    @Column(length = 1000)
    private String description;
    @Column(length = 1000)
    private String image;
    @Column(nullable = false)
    private Double rate;
    @Column(length = 120)
    private String estimatedDuration;
    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;
    @Builder.Default
    private Integer sortOrder = 0;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
}
