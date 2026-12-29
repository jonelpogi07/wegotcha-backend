package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.Notification;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.mapper.UserMapper;
import java.time.LocalDateTime;
import static com.wegotcha.backend.service.NotificationTl.tl;

public record NotificationDTO(Long id, String type, String title, String body, String link,
                              LocalDateTime readAt, LocalDateTime createdAt, String eventKey,
                              Long actorId, String actorName, String actorAvatarUrl) {
    public static NotificationDTO from(Notification n, boolean tagalog) {
        User actor = n.getActor();
        return new NotificationDTO(n.getId(), n.getType(), tagalog ? tl(n.getTitle()) : n.getTitle(), tagalog ? tl(n.getBody()) : n.getBody(), n.getLink(),
                n.getReadAt(), n.getCreatedAt(), n.getEventKey(),
                actor == null ? null : actor.getId(), actor == null ? null : UserMapper.toSummary(actor).getFullName(), actor == null ? null : actor.getProfileImage());
    }
}
