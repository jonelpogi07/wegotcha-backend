package com.wegotcha.backend.service;

/** Published inside the send transaction; ChatPushListener pushes it to the recipient after commit. */
public record ChatMessageSentEvent(Long threadId, Long messageId, Long senderId, String senderName,
                                   Long recipientId, String body, String type) {
}
