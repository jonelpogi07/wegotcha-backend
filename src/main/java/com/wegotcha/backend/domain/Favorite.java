package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A gig, gigster, store, service or stay someone saved to find again. */
@Entity
@Table(name = "favorites", uniqueConstraints = @UniqueConstraint(name = "uk_favorites", columnNames = {"user_id", "kind", "business_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Favorite {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, columnDefinition = "varchar(20)")
    private SavedKind kind;
    /** The id of the saved thing, whatever its kind. */
    @Column(name = "business_id", nullable = false)
    private Long businessId;
    @Column(nullable = false)
    private LocalDateTime createdAt;
}
