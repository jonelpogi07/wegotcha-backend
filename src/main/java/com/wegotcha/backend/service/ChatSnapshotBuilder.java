package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.ChatMessage;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class ChatSnapshotBuilder {
    private static final int MAX_MESSAGES = 10;
    private static final int MAX_MESSAGE_LENGTH = 800;
    private static final int MAX_SNAPSHOT_LENGTH = 8_000;
    private static final Pattern IMAGE_DATA_URL = Pattern.compile("(?i)data:image/[^\\s\"'<>]+");

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private ChatSnapshotBuilder() {
    }

    static String build(List<ChatMessage> chronologicalMessages) {
        int first = Math.max(0, chronologicalMessages.size() - MAX_MESSAGES);
        String snapshot = chronologicalMessages.subList(first, chronologicalMessages.size()).stream()
            .map(ChatSnapshotBuilder::formatMessage)
            .filter(line -> !line.isBlank())
            .collect(Collectors.joining("\n"));
        return snapshot.length() <= MAX_SNAPSHOT_LENGTH
            ? snapshot
            : snapshot.substring(snapshot.length() - MAX_SNAPSHOT_LENGTH);
    }

    /** Links of the photos among these messages that were not deleted yet. */
    static List<String> photos(List<ChatMessage> messages) {
        return messages.stream().filter(m -> "photo".equals(m.getType()) && m.getData() != null).map(m -> {
            try {
                return JSON.readTree(m.getData()).path("url").asText(null);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                return null;
            }
        }).filter(java.util.Objects::nonNull).toList();
    }

    static String cleanText(String text) {
        return IMAGE_DATA_URL.matcher(text).replaceAll("[image attachment omitted]")
            .replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", "");
    }

    private static String formatMessage(ChatMessage message) {
        if (message.getBody() == null || message.getBody().isBlank()) return "";
        String body = cleanText(message.getBody());
        if (body.length() > MAX_MESSAGE_LENGTH) {
            body = body.substring(0, MAX_MESSAGE_LENGTH) + " [truncated]";
        }
        String sender = message.getSender() == null
            ? "System"
            : "Participant " + message.getSender().getId();
        return (message.getCreatedAt() != null ? message.getCreatedAt() + " " : "")
            + sender + ": " + body;
    }
}
