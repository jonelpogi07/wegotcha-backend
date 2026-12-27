package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.dto.HelpQuestionRequest;
import com.wegotcha.backend.dto.NotificationDTO;
import com.wegotcha.backend.repository.NotificationRepository;
import com.wegotcha.backend.service.HelpService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class HelpController {
    private final HelpService help;
    private final CurrentUser currentUser;
    private final NotificationRepository notifications;

    @PostMapping("/help/match")
    public Map<String, List<String>> match(@Valid @RequestBody HelpQuestionRequest request) {
        return Map.of("topics", help.match(currentUser.get().getId(), request.question()));
    }

    @PostMapping("/help/support")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void support(@Valid @RequestBody HelpQuestionRequest request) {
        help.support(currentUser.requireNonAdmin(), request.question());
    }

    @GetMapping("/admin/help-requests")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<NotificationDTO> requests(@RequestParam(defaultValue = "0") int page) {
        return notifications.findHelpRequests(PageRequest.of(Math.max(0, page), 20)).map(n -> NotificationDTO.from(n, false));
    }

    @PostMapping("/admin/help-requests/{id}/answered")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void answered(@PathVariable Long id) {
        notifications.answerHelpRequest(id, ManilaTime.now());
    }
}
