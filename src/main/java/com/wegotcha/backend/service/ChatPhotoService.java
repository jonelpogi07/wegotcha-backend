package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.ChatMessage;
import com.wegotcha.backend.domain.ChatPhoto;
import com.wegotcha.backend.repository.ChatMessageRepository;
import com.wegotcha.backend.repository.ChatPhotoRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Sends one chat photo in three steps: reserve a row under a lock, upload outside any transaction, save the message.
 * TransactionTemplate on purpose: an annotation is ignored when a class calls its own method.
 */
@Slf4j
@Service
public class ChatPhotoService {
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9-]{1,64}");
    /** A reserved row with no message after this long was left by a try that died. */
    private static final int ABANDONED_MINUTES = 5;
    private static final String PERSON_LIMIT = "You've reached today's photo limit. You can still send messages.";
    private static final String TOTAL_LIMIT = "Photos are unavailable until tomorrow. You can still send messages.";

    private final ChatPhotoRepository photos;
    private final ChatMessageRepository messages;
    private final CloudinaryService cloudinary;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final int perChat;
    private final int perPerson;
    private final int total;
    private final long maxBytes;

    public ChatPhotoService(ChatPhotoRepository photos, ChatMessageRepository messages, CloudinaryService cloudinary,
                            PlatformTransactionManager transactions, ObjectMapper json,
                            @Value("${app.chat.photos.per-chat-daily}") int perChat,
                            @Value("${app.chat.photos.per-person-daily}") int perPerson,
                            @Value("${app.chat.photos.total-daily}") int total,
                            @Value("${app.chat.photos.max-bytes}") long maxBytes) {
        this.photos = photos;
        this.messages = messages;
        this.cloudinary = cloudinary;
        this.tx = new TransactionTemplate(transactions);
        this.json = json;
        this.perChat = perChat;
        this.perPerson = perPerson;
        this.total = total;
        this.maxBytes = maxBytes;
    }

    /** {@code sent} is set when this photo is already a message; otherwise the row to upload for. */
    private record Reservation(ChatMessage sent, Long id, String publicId, LocalDateTime createdAt) {}

    /**
     * The caller has already checked that this person may write in the thread.
     * {@code post} saves and announces the message for the given data; it runs inside a transaction.
     */
    public ChatMessage send(Long userId, Long threadId, String clientKey, MultipartFile file, Function<String, ChatMessage> post) {
        if (clientKey == null || !KEY.matcher(clientKey).matches()) throw bad("This photo could not be sent. Please choose it again.");
        if (file != null && file.getSize() > maxBytes) throw bad("This photo is too large to send. Please choose another one.");
        CloudinaryService.readImage(file);

        Reservation r = tx.execute(s -> reserve(userId, threadId, clientKey));
        if (r.sent() != null) return r.sent();

        String url;
        try {
            url = cloudinary.uploadAs(file, r.publicId());
        } catch (RuntimeException e) {
            // A failed try must not use up the limit. The upload may still have arrived, so try to delete it too.
            if (photos.deleteUnsent(r.id(), r.createdAt()) > 0) discard(r.publicId());
            throw e;
        }
        try {
            return tx.execute(s -> {
                ChatMessage m = post.apply(data(url));
                if (photos.attach(r.id(), m.getId(), url) == 0) throw busy(); // rolls the message back
                return m;
            });
        } catch (RuntimeException e) {
            Long other = photos.messageIdOf(r.id());
            if (other != null) return messages.findById(other).orElseThrow();
            // Delete first: if that fails the row stays, and the cleanup deletes both later.
            if (photos.isUnsent(r.id(), r.createdAt()) && discard(r.publicId())) photos.deleteUnsent(r.id(), r.createdAt());
            throw e;
        }
    }

    private Reservation reserve(Long userId, Long threadId, String clientKey) {
        photos.lockReservations();
        LocalDateTime now = ManilaTime.now().truncatedTo(ChronoUnit.MICROS); // what the database keeps
        LocalDateTime today = now.toLocalDate().atStartOfDay();
        ChatPhoto row = photos.findByUserIdAndClientKey(userId, clientKey).orElse(null);
        int own = 0;
        if (row != null) {
            if (!row.getThreadId().equals(threadId)) throw bad("This photo could not be sent. Please choose it again.");
            if (row.getMessageId() != null) return new Reservation(messages.findById(row.getMessageId()).orElseThrow(), null, null, null);
            if (row.getCreatedAt().isAfter(now.minusMinutes(ABANDONED_MINUTES))) throw busy();
            if (!row.getCreatedAt().isBefore(today)) own = 1; // an abandoned try does not count against itself
        }
        if (photos.countByUserIdAndThreadIdAndCreatedAtGreaterThanEqual(userId, threadId, today) - own >= perChat
                || photos.countByUserIdAndCreatedAtGreaterThanEqual(userId, today) - own >= perPerson) throw limit(PERSON_LIMIT);
        if (photos.countByCreatedAtGreaterThanEqual(today) - own >= total) throw limit(TOTAL_LIMIT);

        if (row == null) {
            row = ChatPhoto.builder().userId(userId).threadId(threadId).clientKey(clientKey)
                    .publicId("gig-marketplace/chat/" + UUID.randomUUID()).build();
        }
        row.setCreatedAt(now);
        row = photos.save(row);
        return new Reservation(null, row.getId(), row.getPublicId(), now);
    }

    private boolean discard(String publicId) {
        try {
            cloudinary.deletePhoto(publicId);
            return true;
        } catch (RuntimeException e) {
            log.warn("Could not delete unused chat photo {}", publicId, e);
            return false;
        }
    }

    private String data(String url) {
        try {
            return json.writeValueAsString(Map.of("url", url));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static ResponseStatusException limit(String m) { return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, m); }
    private static ResponseStatusException busy() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "This photo is still sending. Please try again in a moment.");
    }
}
