package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.Notification;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationServiceTest {
    private final NotificationRepository repo = mock(NotificationRepository.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final NotificationService service = new NotificationService(repo, publisher);
    private final User to = User.builder().id(1L).build();
    private final User actor = User.builder().id(2L).build();

    @Test
    void savesRowAndPublishesEvent() {
        when(repo.save(any(Notification.class))).thenAnswer(i -> {
            Notification n = i.getArgument(0);
            n.setId(99L);
            return n;
        });
        service.notify(to, actor, NotificationType.APPLICATION, "New applicant", "Kai applied", "/jobs/8", "application:45");

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(repo, times(1)).save(saved.capture());
        Notification n = saved.getValue();
        assertEquals(to, n.getUser());
        assertEquals(actor, n.getActor());
        assertEquals("APPLICATION", n.getType());
        assertEquals("New applicant", n.getTitle());
        assertEquals("Kai applied", n.getBody());
        assertEquals("/jobs/8", n.getLink());
        assertEquals("application:45", n.getEventKey());
        assertNotNull(n.getCreatedAt());
        verify(publisher).publishEvent(new NotificationCreatedEvent(99L));
    }

    @Test
    void reportsAndAdminsShowNoPerson() {
        when(repo.save(any(Notification.class))).thenAnswer(i -> i.getArgument(0));
        User admin = User.builder().id(3L).role(Role.ADMIN).build();
        service.notify(to, actor, NotificationType.REPORT, "You were reported", "b", "/x", "r");
        service.notify(to, admin, NotificationType.ACCOUNT, "t", "b", "/x", "a");

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(repo, times(2)).save(saved.capture());
        saved.getAllValues().forEach(n -> assertNull(n.getActor()));
    }

    @Test
    void longFieldsAreTruncatedToColumnSizes() {
        when(repo.save(any(Notification.class))).thenAnswer(i -> i.getArgument(0));
        assertDoesNotThrow(() -> service.notify(to, null, NotificationType.WALLET,
            "t".repeat(300), "b".repeat(1500), "/".repeat(600), "k"));

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(repo).save(saved.capture());
        assertEquals(200, saved.getValue().getTitle().length());
        assertEquals(1000, saved.getValue().getBody().length());
        assertEquals(500, saved.getValue().getLink().length());
    }

    @Test
    void skipsWhenRecipientIsTheActor() {
        service.notify(to, to, NotificationType.GIG, "t", "b", "/x", "k");
        verify(repo, never()).save(any());
    }

    @Test
    void skipsDuplicateEventKey() {
        when(repo.existsByUserIdAndEventKey(1L, "k")).thenReturn(true);
        service.notify(to, actor, NotificationType.GIG, "t", "b", "/x", "k");
        verify(repo, never()).save(any());
        verify(publisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void nullEventKeyAlwaysSaves() {
        when(repo.save(any(Notification.class))).thenAnswer(i -> i.getArgument(0));
        service.notify(to, null, NotificationType.ACCOUNT, "t", "b", "/x", null);
        verify(repo, never()).existsByUserIdAndEventKey(any(), any());
        verify(repo).save(any(Notification.class));
    }

    @Test
    void skipsNullRecipient() {
        service.notify(null, actor, NotificationType.GIG, "t", "b", "/x", "k");
        verify(repo, never()).save(any());
    }
}
