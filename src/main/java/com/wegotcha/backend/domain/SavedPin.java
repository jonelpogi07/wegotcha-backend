package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A place someone uses often besides home, like work or a relative's house. Private to its owner. */
@Entity
@Table(name = "saved_pins", indexes = @Index(name = "idx_saved_pins_user", columnList = "user_id"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SavedPin {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(nullable = false, length = 40)
    private String name;
    @Column(nullable = false)
    private Double lat;
    @Column(nullable = false)
    private Double lng;
    private String landmark;
    @Column(nullable = false)
    private LocalDateTime createdAt;
}
