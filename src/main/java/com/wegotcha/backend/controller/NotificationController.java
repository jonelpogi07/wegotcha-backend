package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.NotificationDTO;
import com.wegotcha.backend.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {
    private final NotificationRepository repository;
    private final CurrentUser currentUser;

    @GetMapping
    public Page<NotificationDTO> list(@RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      @RequestParam(required = false) String lang) {
        User user = currentUser.requireNonAdmin();
        return repository.findByUserIdOrderByCreatedAtDescIdDesc(user.getId(),
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)))).map(n -> NotificationDTO.from(n, "tl".equals(lang)));
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount() {
        User user = currentUser.requireNonAdmin();
        return Map.of("count", repository.countByUserIdAndReadAtIsNull(user.getId()));
    }

    @PostMapping("/{id}/read")
    @Transactional
    public ResponseEntity<Void> markRead(@PathVariable Long id) {
        User user = currentUser.requireNonAdmin();
        var n = repository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found"));
        if (n.getReadAt() == null) {
            n.setReadAt(ManilaTime.now());
            repository.save(n);
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/read-all")
    @Transactional
    public ResponseEntity<Void> markAllRead() {
        User user = currentUser.requireNonAdmin();
        repository.markAllRead(user.getId(), ManilaTime.now());
        return ResponseEntity.noContent().build();
    }
}
