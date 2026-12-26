package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A friend who entered someone's invite code. The coins are the ones promised that day; paidAt is set once. */
@Entity
@Table(name = "invites", uniqueConstraints = @UniqueConstraint(name = "uk_invites_friend", columnNames = "friend_id"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Invite {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "inviter_id", nullable = false)
    private Long inviterId;
    @Column(name = "friend_id", nullable = false)
    private Long friendId;
    @Column(name = "inviter_coins", nullable = false)
    private Integer inviterCoins;
    @Column(name = "friend_coins", nullable = false)
    private Integer friendCoins;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "paid_at")
    private LocalDateTime paidAt;
}
