package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.Notification;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NotificationControllerTest {
    private final NotificationRepository repo = mock(NotificationRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final NotificationController controller = new NotificationController(repo, currentUser);

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(7L).build());
    }

    @Test
    void markReadOfSomeoneElsesNotificationIs404() {
        when(repo.findByIdAndUserId(5L, 7L)).thenReturn(Optional.empty());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.markRead(5L));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        verify(repo, never()).save(any());
    }

    @Test
    void markReadSetsReadAtOnce() {
        Notification n = Notification.builder().id(5L).build();
        when(repo.findByIdAndUserId(5L, 7L)).thenReturn(Optional.of(n));
        controller.markRead(5L);
        LocalDateTime first = n.getReadAt();
        assertNotNull(first);
        controller.markRead(5L);
        assertEquals(first, n.getReadAt());
        verify(repo, times(1)).save(n);
    }

    @Test
    void unreadCountIsForCurrentUser() {
        when(repo.countByUserIdAndReadAtIsNull(7L)).thenReturn(3L);
        assertEquals(Map.of("count", 3L), controller.unreadCount());
    }

    @Test
    void theListIsTagalogWhenThePhoneAsksForIt() {
        when(repo.findByUserIdOrderByCreatedAtDescIdDesc(eq(7L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(Notification.builder().id(1L).title("New offer").body("Something else").build())));
        assertEquals("Bagong alok", controller.list(0, 20, "tl").getContent().get(0).title());
        assertEquals("Something else", controller.list(0, 20, "tl").getContent().get(0).body());
        assertEquals("New offer", controller.list(0, 20, null).getContent().get(0).title());
    }

    @Test
    void pageSizeIsClamped() {
        when(repo.findByUserIdOrderByCreatedAtDescIdDesc(eq(7L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));
        controller.list(-1, 10_000, null);
        controller.list(0, 0, null);
        var cap = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(repo, times(2)).findByUserIdOrderByCreatedAtDescIdDesc(eq(7L), cap.capture());
        assertEquals(50, cap.getAllValues().get(0).getPageSize());
        assertEquals(0, cap.getAllValues().get(0).getPageNumber());
        assertEquals(1, cap.getAllValues().get(1).getPageSize());
    }
}
