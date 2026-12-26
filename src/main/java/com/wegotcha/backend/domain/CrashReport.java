package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One problem the app or website hit, however many times it happened. */
@Entity
@Table(name = "crash_reports", uniqueConstraints = @UniqueConstraint(name = "uk_crash_reports_fingerprint", columnNames = "fingerprint"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CrashReport {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(nullable = false, length = 64)
    private String fingerprint;
    @Column(nullable = false, length = 10)
    private String source;
    @Column(length = 60)
    private String version;
    @Column(length = 200)
    private String place;
    @Column(nullable = false, length = 500)
    private String message;
    @Column(length = 4000)
    private String stack;
    @Column(nullable = false)
    private Integer seenCount;
    @Column(nullable = false)
    private LocalDateTime firstSeenAt;
    @Column(nullable = false)
    private LocalDateTime lastSeenAt;
}
