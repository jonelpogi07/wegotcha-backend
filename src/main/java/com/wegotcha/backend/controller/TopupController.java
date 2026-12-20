package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.CreateTopupRequest;
import com.wegotcha.backend.dto.TopupRequestDTO;
import com.wegotcha.backend.service.GigcoinTopupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/topups")
@RequiredArgsConstructor
public class TopupController {
    private final GigcoinTopupService topupService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TopupRequestDTO create(@Valid @RequestBody CreateTopupRequest request) {
        return topupService.create(request);
    }

    @GetMapping("/mine")
    public java.util.List<TopupRequestDTO> mine() {
        return topupService.mine();
    }
}
