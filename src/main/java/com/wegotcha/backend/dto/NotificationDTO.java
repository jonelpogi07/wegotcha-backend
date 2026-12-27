package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.Notification;
import java.time.LocalDateTime;
import static com.wegotcha.backend.service.NotificationTl.tl;

public record NotificationDTO(Long id, String type, String title, String body, String link,
                              LocalDateTime readAt, LocalDateTime createdAt, String eventKey) {
    public static NotificationDTO from(Notification n, boolean tagalog) {
        return new NotificationDTO(n.getId(), n.getType(), tagalog ? tl(n.getTitle()) : n.getTitle(), tagalog ? tl(n.getBody()) : n.getBody(), n.getLink(),
                n.getReadAt(), n.getCreatedAt(), n.getEventKey());
    }
}
