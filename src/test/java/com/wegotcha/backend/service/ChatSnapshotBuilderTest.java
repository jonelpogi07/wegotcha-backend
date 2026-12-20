package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.ChatMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatSnapshotBuilderTest {
    @Test
    void omitsImageDataUrlsAndKeepsRecentReadableText() {
        ChatMessage message = ChatMessage.builder()
            .body("Please review this image data:image/png;base64,QUJDREVGRw== and my note.")
            .build();

        String snapshot = ChatSnapshotBuilder.build(List.of(message));

        assertTrue(snapshot.contains("Please review this image"));
        assertTrue(snapshot.contains("[image attachment omitted]"));
        assertTrue(snapshot.contains("and my note."));
        assertFalse(snapshot.contains("QUJDREVGRw=="));
        assertFalse(snapshot.contains("data:image/"));
    }
}
