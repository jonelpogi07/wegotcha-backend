package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.ChatMessage;
import com.wegotcha.backend.domain.ChatPhoto;
import com.wegotcha.backend.repository.ChatMessageRepository;
import com.wegotcha.backend.repository.ChatPhotoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Reserve, upload, save: what happens when one of them is refused or fails. The counting runs on a real database in ChatPhotoLimitTest. */
class ChatPhotoServiceTest {
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    private final ChatPhotoRepository rows = mock(ChatPhotoRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final CloudinaryService cloudinary = mock(CloudinaryService.class);
    private final ChatPhotoService service = new ChatPhotoService(rows, messages, cloudinary,
            mock(PlatformTransactionManager.class), new ObjectMapper(), 10, 20, 200, 2 * 1024 * 1024);
    private final Function<String, ChatMessage> post = data -> ChatMessage.builder().id(90L).data(data).build();

    @BeforeEach
    void fine() {
        when(rows.save(any())).thenAnswer(i -> {
            ChatPhoto p = i.getArgument(0);
            p.setId(5L);
            return p;
        });
        when(rows.attach(anyLong(), anyLong(), anyString())).thenReturn(1);
        when(rows.messageIdOf(anyLong())).thenReturn(null);
        when(rows.deleteUnsent(anyLong(), any())).thenReturn(1);
        when(rows.isUnsent(anyLong(), any())).thenReturn(true);
        when(cloudinary.uploadAs(any(), anyString())).thenReturn("https://res.cloudinary.com/x/a.jpg");
    }

    private ChatMessage send(String key, byte[] bytes) {
        return service.send(1L, 40L, key, new MockMultipartFile("file", "a.jpg", "image/jpeg", bytes), post);
    }

    private ResponseStatusException refused(String key, byte[] bytes) {
        return assertThrows(ResponseStatusException.class, () -> send(key, bytes));
    }

    private ChatPhoto existing(Long messageId, int minutesOld) {
        ChatPhoto p = ChatPhoto.builder().id(5L).userId(1L).threadId(40L).clientKey("k").publicId("gig-marketplace/chat/old")
                .messageId(messageId).createdAt(ManilaTime.now().minusMinutes(minutesOld)).build();
        when(rows.findByUserIdAndClientKey(1L, "k")).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void uploadsUnderItsOwnNameAndLinksTheMessage() {
        ChatMessage m = send("k", JPEG);
        assertEquals("{\"url\":\"https://res.cloudinary.com/x/a.jpg\"}", m.getData());
        verify(cloudinary).uploadAs(any(), startsWith("gig-marketplace/chat/"));
        verify(rows).attach(5L, 90L, "https://res.cloudinary.com/x/a.jpg");
    }

    @Test
    void aBadKeyOrImageIsRefusedBeforeARowIsReserved() {
        assertEquals(400, refused("", JPEG).getStatusCode().value());
        assertEquals(400, refused("a b", JPEG).getStatusCode().value());
        assertEquals(400, refused("x".repeat(65), JPEG).getStatusCode().value());
        assertEquals(400, refused("k", new byte[20]).getStatusCode().value());
        ResponseStatusException big = refused("k", java.util.Arrays.copyOf(JPEG, 2 * 1024 * 1024 + 1));
        assertEquals("This photo is too large to send. Please choose another one.", big.getReason());
        verifyNoInteractions(rows, cloudinary);
    }

    @Test
    void eachLimitHasItsTextAndNeverReachesCloudinary() {
        String mine = "You've reached today's photo limit. You can still send messages.";
        when(rows.countByUserIdAndThreadIdAndCreatedAtGreaterThanEqual(anyLong(), anyLong(), any())).thenReturn(10L);
        assertEquals(mine, refused("k", JPEG).getReason());
        when(rows.countByUserIdAndThreadIdAndCreatedAtGreaterThanEqual(anyLong(), anyLong(), any())).thenReturn(0L);
        when(rows.countByUserIdAndCreatedAtGreaterThanEqual(anyLong(), any())).thenReturn(20L);
        assertEquals(mine, refused("k", JPEG).getReason());
        when(rows.countByUserIdAndCreatedAtGreaterThanEqual(anyLong(), any())).thenReturn(0L);
        when(rows.countByCreatedAtGreaterThanEqual(any())).thenReturn(200L);
        ResponseStatusException e = refused("k", JPEG);
        assertEquals("Photos are unavailable until tomorrow. You can still send messages.", e.getReason());
        assertEquals(429, e.getStatusCode().value());
        verify(rows, never()).save(any());
        verifyNoInteractions(cloudinary);
    }

    @Test
    void theSameKeyAnswersTheSameMessageWithoutAnotherUpload() {
        existing(90L, 60);
        ChatMessage saved = ChatMessage.builder().id(90L).build();
        when(messages.findById(90L)).thenReturn(Optional.of(saved));
        assertSame(saved, send("k", JPEG));
        verifyNoInteractions(cloudinary);
    }

    @Test
    void theSameKeyWhileUploadingWaitsAndAnAbandonedOneIsTakenOver() {
        existing(null, 4);
        assertEquals(503, refused("k", JPEG).getStatusCode().value());
        verifyNoInteractions(cloudinary);

        ChatPhoto old = existing(null, 6);
        // Its own place does not count against it.
        when(rows.countByUserIdAndThreadIdAndCreatedAtGreaterThanEqual(anyLong(), anyLong(), any()))
                .thenReturn(old.getCreatedAt().toLocalDate().equals(ManilaTime.today()) ? 10L : 9L);
        send("k", JPEG);
        verify(cloudinary).uploadAs(any(), eq("gig-marketplace/chat/old"));
        assertTrue(old.getCreatedAt().isAfter(ManilaTime.now().minusMinutes(1)));
    }

    @Test
    void aFailedUploadFreesThePlace() {
        when(cloudinary.uploadAs(any(), anyString())).thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY));
        doThrow(new IllegalStateException("down")).when(cloudinary).deletePhoto(anyString());
        assertEquals(502, refused("k", JPEG).getStatusCode().value());
        verify(rows).deleteUnsent(eq(5L), any());
    }

    @Test
    void aMessageThatCannotBeSavedDeletesTheUpload() {
        Function<String, ChatMessage> broken = data -> { throw new IllegalStateException("db"); };
        MockMultipartFile file = new MockMultipartFile("file", "a.jpg", "image/jpeg", JPEG);
        assertThrows(IllegalStateException.class, () -> service.send(1L, 40L, "k", file, broken));
        verify(cloudinary).deletePhoto(startsWith("gig-marketplace/chat/"));
        verify(rows).deleteUnsent(eq(5L), any());

        // If Cloudinary cannot delete it, the row stays for the cleanup.
        clearInvocations(rows);
        doThrow(new IllegalStateException("down")).when(cloudinary).deletePhoto(anyString());
        assertThrows(IllegalStateException.class, () -> service.send(1L, 40L, "k", file, broken));
        verify(rows, never()).deleteUnsent(anyLong(), any());
    }
}
