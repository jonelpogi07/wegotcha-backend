package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findByThreadIdOrderByCreatedAtAscIdAsc(Long threadId);
    List<ChatMessage> findBySenderIdOrderByCreatedAtAsc(Long senderId);
    List<ChatMessage> findByThreadIdOrderByCreatedAtDescIdDesc(Long threadId, Pageable pageable);
    List<ChatMessage> findTop10ByThreadIdOrderByCreatedAtDescIdDesc(Long threadId);
    ChatMessage findTop1ByThreadIdOrderByCreatedAtDescIdDesc(Long threadId);
    long countByThreadIdAndReadAtIsNullAndSenderIdNot(Long threadId, Long senderId);
    // Counts sender-less system notices too (stay threads); the derived query above skips NULL senders.
    @org.springframework.data.jpa.repository.Query("SELECT COUNT(m) FROM ChatMessage m WHERE m.threadId = :threadId AND m.readAt IS NULL " +
            "AND (m.sender IS NULL OR m.sender.id <> :userId) AND (m.type IS NULL OR m.type <> 'system')")
    long countUnreadForUser(@org.springframework.data.repository.query.Param("threadId") Long threadId,
                            @org.springframework.data.repository.query.Param("userId") Long userId);
    // User-typed messages have type NULL, so every filter keeps NULL rows; legacy 'system' rows are hidden.
    @org.springframework.data.jpa.repository.Query("SELECT m FROM ChatMessage m WHERE m.threadId = :threadId " +
            "AND (m.type IS NULL OR m.type <> 'system') ORDER BY m.createdAt DESC, m.id DESC")
    List<ChatMessage> findVisibleLatest(@org.springframework.data.repository.query.Param("threadId") Long threadId, Pageable p);
    @org.springframework.data.jpa.repository.Query("SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END FROM ChatMessage m " +
            "WHERE m.threadId = :threadId AND (m.type IS NULL OR m.type IN ('text', 'marker', 'photo'))")
    boolean hasConversation(@org.springframework.data.repository.query.Param("threadId") Long threadId);
    @org.springframework.data.jpa.repository.Query("SELECT m FROM ChatMessage m WHERE m.threadId = :threadId AND m.id > :afterId " +
            "AND (m.type IS NULL OR m.type <> 'system') ORDER BY m.id ASC")
    List<ChatMessage> findVisibleAfter(@org.springframework.data.repository.query.Param("threadId") Long threadId,
                                       @org.springframework.data.repository.query.Param("afterId") Long afterId, Pageable p);
    boolean existsByThreadIdAndTypeAndDataContaining(Long threadId, String type, String data);
    List<ChatMessage> findByThreadIdAndIdGreaterThan(Long threadId, Long afterId);
    List<ChatMessage> findByThreadIdAndIdGreaterThanOrderByIdAsc(Long threadId, Long afterId, Pageable pageable);
}