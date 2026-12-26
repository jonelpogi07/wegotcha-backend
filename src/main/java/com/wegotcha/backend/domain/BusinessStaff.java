package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Someone the owner lets run one store, service or property. Not active until they accept. The row is deleted when they leave. */
@Entity
@Table(name = "business_staff", uniqueConstraints = @UniqueConstraint(name = "uk_business_staff", columnNames = {"kind", "business_id", "user_id"}),
        indexes = @Index(name = "idx_business_staff_user", columnList = "user_id"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class BusinessStaff {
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
    @Column(nullable = false)
    private boolean active;
    @Column(nullable = false)
    private boolean canConfirmPayments;
    @Builder.Default
    @Column(nullable = false)
    private LocalDateTime createdAt = ManilaTime.now();
}
