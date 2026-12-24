package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.AdminNumbersDTO;
import com.wegotcha.backend.service.AdminNumbersService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/admin/numbers")
@RequiredArgsConstructor
public class AdminNumbersController {
    private final AdminNumbersService numbers;

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public AdminNumbersDTO numbers(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return numbers.numbers(from, to);
    }
}
