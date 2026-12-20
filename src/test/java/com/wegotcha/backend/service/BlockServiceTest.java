package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.domain.UserBlock;
import com.wegotcha.backend.dto.UserSummaryDTO;
import com.wegotcha.backend.repository.UserBlockRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BlockServiceTest {
    private final UserBlockRepository blocks = mock(UserBlockRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final BlockService service = new BlockService(blocks, users);

    private final User me = User.builder().id(1L).build();
    private final User other = User.builder().id(2L).build();

    @Test
    void blockSelfRejected() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.block(me, 1L));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        verify(blocks, never()).save(any());
    }

    @Test
    void blockTwiceIsIdempotent() {
        when(users.findById(2L)).thenReturn(Optional.of(other));
        when(blocks.existsByBlockerIdAndBlockedId(1L, 2L)).thenReturn(false, true);
        service.block(me, 2L);
        service.block(me, 2L);
        verify(blocks, times(1)).save(any(UserBlock.class));
    }

    @Test
    void unblockNotBlockedIsNoop() {
        when(blocks.findByBlockerIdAndBlockedId(1L, 2L)).thenReturn(Optional.empty());
        service.unblock(me, 2L);
        verify(blocks, never()).delete(any());
    }

    @Test
    void blockedEitherWayIncludesBothDirections() {
        when(blocks.findByBlockerIdOrBlockedId(1L, 1L)).thenReturn(List.of(
            UserBlock.builder().blocker(me).blocked(other).build(),
            UserBlock.builder().blocker(User.builder().id(3L).build()).blocked(me).build()));
        assertEquals(java.util.Set.of(2L, 3L), service.blockedEitherWay(1L));
    }

    @Test
    void blockAdminTargetRejected() {
        when(users.findById(9L)).thenReturn(Optional.of(User.builder().id(9L).role(Role.ADMIN).build()));
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.block(me, 9L));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void listBlockedReturnsSummariesOfBlockedUsers() {
        when(blocks.findByBlockerIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(
            UserBlock.builder().blocker(me).blocked(User.builder().id(2L).firstName("Ana").lastName("Cruz").build()).build()));
        List<UserSummaryDTO> result = service.listBlocked(me);
        assertEquals(1, result.size());
        assertEquals("Ana Cruz", result.get(0).getFullName());
    }

    @Test
    void hiddenOwnerIdsIsNeverEmpty() {
        // SQL "NOT IN ()" is invalid, so a stand-in id is returned when nobody is blocked.
        assertEquals(java.util.Set.of(-1L), service.hiddenOwnerIds(null));
    }

    @Test
    void hideIfBlockedReturns404EitherWayAndIgnoresGuests() {
        when(blocks.existsByBlockerIdAndBlockedId(2L, 1L)).thenReturn(true);
        User viewer = User.builder().id(1L).build();
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.hideIfBlocked(viewer, 2L));
        assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
        assertDoesNotThrow(() -> service.hideIfBlocked(null, 2L));
        assertDoesNotThrow(() -> service.hideIfBlocked(viewer, 3L));
    }
}
