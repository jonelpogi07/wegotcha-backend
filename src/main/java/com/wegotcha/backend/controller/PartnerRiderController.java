package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.LocationRequest;
import com.wegotcha.backend.dto.PartnerRiderDTO;
import com.wegotcha.backend.dto.PartnerRiderRequest;
import com.wegotcha.backend.service.PartnerRiderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PartnerRiderController {
    private final PartnerRiderService riders;

    @PostMapping("/partner-riders")
    public PartnerRiderDTO apply(@Valid @RequestBody PartnerRiderRequest req) { return riders.apply(req); }

    @PutMapping("/partner-riders/me")
    public PartnerRiderDTO resubmit(@Valid @RequestBody PartnerRiderRequest req) { return riders.resubmit(req); }

    @GetMapping("/partner-riders/me")
    public PartnerRiderDTO mine() {
        return riders.me().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No rider application found"));
    }

    @PutMapping("/partner-riders/me/availability")
    public PartnerRiderDTO availability(@RequestBody Map<String, Boolean> body) {
        return riders.setAvailable(Boolean.TRUE.equals(body.get("available")));
    }

    @PostMapping("/rider/location")
    public Map<String, Boolean> location(@Valid @RequestBody LocationRequest req) {
        return Map.of("delivering", riders.updateLocation(req.getLat(), req.getLng()));
    }
}
