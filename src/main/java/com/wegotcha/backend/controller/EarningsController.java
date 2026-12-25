package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.dto.EarningsDTO;
import com.wegotcha.backend.service.EarningsService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** The signed-in earner's own money and schedule. */
@RestController
@RequestMapping("/api/v1/earnings")
@RequiredArgsConstructor
public class EarningsController {
    private final EarningsService earnings;
    private final CurrentUser currentUser;

    @GetMapping
    public EarningsDTO summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return earnings.summary(currentUser.requireNonAdmin().getId(), from, to);
    }

    @GetMapping("/ledger")
    public Page<EarningsDTO.Entry> ledger(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                          @RequestParam(required = false) String kind,
                                          @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return earnings.ledger(currentUser.requireNonAdmin().getId(), from, to, kind, page, size);
    }

    @GetMapping("/schedule")
    public List<EarningsDTO.Event> schedule() {
        return earnings.schedule(currentUser.requireNonAdmin().getId());
    }
}
