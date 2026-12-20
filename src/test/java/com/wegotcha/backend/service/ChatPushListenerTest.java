package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatPushListenerTest {
    private final UserRepository users = mock(UserRepository.class);
    private final PushService push = mock(PushService.class);
    private final ChatPushListener listener = new ChatPushListener(users, push);
    private final User recipient = User.builder().id(7L).build();

    @BeforeEach
    void setUp() {
        when(push.isEnabled()).thenReturn(true);
        when(users.findById(7L)).thenReturn(Optional.of(recipient));
    }

    private ChatMessageSentEvent event(String name, String body, String type) {
        return new ChatMessageSentEvent(40L, 1L, 8L, name, 7L, body, type);
    }

    @Test
    void recipientGetsExactlyOnePushWithChatPayload() {
        listener.onSent(event("Ali Reyes", "  see you\n\n at   9 ", null));
        verify(push, times(1)).sendChat(recipient, "Ali Reyes", "see you at 9", "/messages/40", "chat-40");
    }

    @Test
    void negativeStayThreadIdsKeepTheirSignInLinkAndTag() {
        listener.onSent(new ChatMessageSentEvent(-2000000012L, 1L, 8L, "Ali", 7L, "hi", "text"));
        verify(push).sendChat(recipient, "Ali", "hi", "/messages/-2000000012", "chat--2000000012");
    }

    @Test
    void senderNeverGetsTheirOwnMessage() {
        listener.onSent(new ChatMessageSentEvent(40L, 1L, 7L, "Me", 7L, "hi", null));
        verify(push, never()).sendChat(any(), any(), any(), any(), any());
    }

    @Test
    void automatedTypesPushNothing() {
        for (String type : new String[] {"marker", "system", "report", "appeal"}) {
            listener.onSent(event("Ali", "hi", type));
        }
        verify(push, never()).sendChat(any(), any(), any(), any(), any());
    }

    @Test
    void blankBodyPushesNothing() {
        listener.onSent(event("Ali", " \n\t ", null));
        listener.onSent(event("Ali", null, null));
        verify(push, never()).sendChat(any(), any(), any(), any(), any());
    }

    @Test
    void pushDisabledStillForwardsForNativePush() {
        when(push.isEnabled()).thenReturn(false);
        listener.onSent(event("Ali", "hi", null));
        verify(push).sendChat(recipient, "Ali", "hi", "/messages/40", "chat-40");
    }

    @Test
    void suspendedRecipientIsSkipped() {
        recipient.setEnabled(false);
        listener.onSent(event("Ali", "hi", null));
        verify(push, never()).sendChat(any(), any(), any(), any(), any());
    }

    @Test
    void longBodyIsTruncatedTo100CodePoints() {
        listener.onSent(event("Ali", "x".repeat(1000), null));
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(push).sendChat(eq(recipient), eq("Ali"), body.capture(), any(), any());
        assertEquals(100, body.getValue().length());
        assertTrue(body.getValue().endsWith("…"));
    }

    @Test
    void truncationNeverSplitsAnEmoji() {
        String s = ChatPushListener.preview("😀".repeat(150));
        assertEquals(100, s.codePointCount(0, s.length()));
        assertTrue(s.startsWith("😀") && s.endsWith("😀…"));
    }

    @Test
    void nullOrBlankSenderNameFallsBack() {
        listener.onSent(event(null, "hi", null));
        listener.onSent(event("   ", "hi", null));
        verify(push, times(2)).sendChat(recipient, "New message", "hi", "/messages/40", "chat-40");
    }
}
