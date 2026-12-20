package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "notification_mutes")
@IdClass(NotificationMuteId.class)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class NotificationMute {
    @Id
    @Column(name = "user_id")
    private Long userId;
    @Id
    @Column(length = 30)
    private String category;
}
