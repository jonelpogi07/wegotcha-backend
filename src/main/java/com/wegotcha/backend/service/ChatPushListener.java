package com.wegotcha.backend.service;

import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Phone push for person-to-person chat messages. Push-only: no notifications row, so Alerts stays chat-free. */
@Component
@RequiredArgsConstructor
public class ChatPushListener {
    static final int MAX_BODY = 100;

    private final UserRepository users;
    private final PushService pushService;

    // Runs after the commit on another thread, so a slow or failing push never touches the send.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSent(ChatMessageSentEvent e) {
        if (e.type() != null && !"text".equals(e.type()) && !"photo".equals(e.type())) return; // marker/system/report/appeal rows never push
        if (e.recipientId() == null || e.recipientId().equals(e.senderId())) return;
        String body = preview(e.body());
        if (body.isEmpty()) return;
        users.findById(e.recipientId())
                .filter(u -> !Boolean.FALSE.equals(u.getEnabled())) // suspended accounts get nothing
                .ifPresent(u -> pushService.sendChat(u,
                        e.senderName() == null || e.senderName().isBlank() ? PushService.NEW_MESSAGE : e.senderName().trim(),
                        body, "/messages/" + e.threadId(), "chat-" + e.threadId()));
    }

    /** Collapses whitespace and caps at MAX_BODY code points, ending with an ellipsis when cut. */
    static String preview(String text) {
        if (text == null) return "";
        String s = text.strip().replaceAll("\\s+", " ");
        if (s.codePointCount(0, s.length()) <= MAX_BODY) return s;
        return s.substring(0, s.offsetByCodePoints(0, MAX_BODY - 1)).stripTrailing() + "…";
    }
}
