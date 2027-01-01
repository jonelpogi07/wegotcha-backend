package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.PolishGigRequest;
import com.wegotcha.backend.dto.PolishGigResponse;
import com.wegotcha.backend.service.AiPolishService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiPolishController {
    private static final int MAX_PER_DAY = 100;
    // shortcut: in-memory counter resets on restart and is per instance; move to the DB if AI spend
    // ever needs a hard guarantee.
    private static final java.util.Map<Long, long[]> DAILY = new java.util.concurrent.ConcurrentHashMap<>();

    private final AiPolishService aiPolishService;
    private final com.wegotcha.backend.common.CurrentUser currentUser;

    @PostMapping("/polish-gig")
    public PolishGigResponse polishGig(@Valid @RequestBody PolishGigRequest request) {
        Long userId = currentUser.requireNonAdmin().getId();
        long today = com.wegotcha.backend.common.ManilaTime.today().toEpochDay();
        long[] bucket = DAILY.computeIfAbsent(userId, k -> new long[]{today, 0});
        synchronized (bucket) {
            if (bucket[0] != today) { bucket[0] = today; bucket[1] = 0; }
            if (++bucket[1] > MAX_PER_DAY) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, "Daily AI polish limit reached");
            }
        }
        return aiPolishService.polishGig(request);
    }
}
