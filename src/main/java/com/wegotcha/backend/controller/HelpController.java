package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.dto.HelpQuestionRequest;
import com.wegotcha.backend.service.HelpService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/help")
@RequiredArgsConstructor
public class HelpController {
    private final HelpService help;
    private final CurrentUser currentUser;

    @PostMapping("/match")
    public Map<String, List<String>> match(@Valid @RequestBody HelpQuestionRequest request) {
        return Map.of("topics", help.match(currentUser.get().getId(), request.question()));
    }

    @PostMapping("/support")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void support(@Valid @RequestBody HelpQuestionRequest request) {
        help.support(currentUser.requireNonAdmin(), request.question());
    }
}
