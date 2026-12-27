package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.SavedPin;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.SavedPinRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SavedPinControllerTest {
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final SavedPinRepository pins = mock(SavedPinRepository.class);
    private final SavedPinController controller = new SavedPinController(currentUser, pins);

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(7L).build());
        when(pins.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void savesForTheCallerOnly() {
        var saved = controller.add(new SavedPinController.Request(" Work ", 15.48, 120.59, " "));
        assertEquals("Work", saved.name());
        assertNull(saved.landmark());
        verify(pins).save(argThat((SavedPin p) -> p.getUserId() == 7L));
        controller.remove(3L);
        verify(pins).deleteByIdAndUserId(3L, 7L);
    }

    @Test
    void needsARealPinAndStopsAtTheLimit() {
        assertThrows(ResponseStatusException.class, () -> controller.add(new SavedPinController.Request("Work", 15.48, null, null)));
        when(pins.countByUserId(7L)).thenReturn((long) SavedPinController.MAX);
        assertThrows(ResponseStatusException.class, () -> controller.add(new SavedPinController.Request("Work", 15.48, 120.59, null)));
        verify(pins, never()).save(any());
    }
}
