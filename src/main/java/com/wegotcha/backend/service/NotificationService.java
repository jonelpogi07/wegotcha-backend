package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.Notification;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationService {
    private final NotificationRepository repository;
    private final ApplicationEventPublisher publisher;

    /** Saves a notification for {@code to}; no-op for a null recipient, the actor themself, or a repeated eventKey. */
    @Transactional
    public void notify(User to, User actor, NotificationType type, String title, String body, String link, String eventKey) {
        if (to == null || (actor != null && to.getId() != null && to.getId().equals(actor.getId()))) return;
        if (eventKey != null) repository.waitForSameMessage(to.getId(), eventKey);
        if (eventKey != null && repository.existsByUserIdAndEventKey(to.getId(), eventKey)) return;
        Notification saved = repository.save(Notification.builder()
                .user(to).actor(shown(actor, type)).type(type.name()).title(cap(title, 200)).body(cap(body, 1000)).link(cap(link, 500))
                .eventKey(eventKey).createdAt(ManilaTime.now()).build());
        publisher.publishEvent(new NotificationCreatedEvent(saved.getId()));
    }

    @Transactional
    public int closeRiderJobs() { return repository.closeRiderJobs(); }

    /** Whose photo the list shows. Admins act for wegotcha, and nobody learns here who reported them. */
    private static User shown(User actor, NotificationType type) {
        return actor == null || actor.getRole() == Role.ADMIN || type == NotificationType.REPORT ? null : actor;
    }

    /** Fits V29's column sizes, so a long admin note can't overflow the insert and roll back the caller. */
    private static String cap(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max); // don't split an emoji
    }
}
