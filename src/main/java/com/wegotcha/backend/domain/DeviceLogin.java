package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Fingerprint login on one phone. The phone holds the key; only its hash is saved here. */
@Entity
@Table(name = "device_logins")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DeviceLogin {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(nullable = false, unique = true, length = 64)
    private String keyHash;
    /** The account's token version when this was turned on; a new password ends it. */
    @Column(nullable = false)
    private Integer tokenVersion;
    @Column(nullable = false)
    private LocalDateTime lastUsedAt;
}
