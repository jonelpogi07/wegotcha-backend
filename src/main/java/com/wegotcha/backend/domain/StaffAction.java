package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One thing a staff member did for the owner. */
@Entity
@Table(name = "staff_actions", indexes = @Index(name = "idx_staff_actions_business", columnList = "kind, business_id, id"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class StaffAction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, columnDefinition = "varchar(20)")
    private BusinessKind kind;
    @Column(name = "business_id", nullable = false)
    private Long businessId;
    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;
    @Column(nullable = false, length = 200)
    private String action;
    @Builder.Default
    @Column(nullable = false)
    private LocalDateTime createdAt = ManilaTime.now();
}
