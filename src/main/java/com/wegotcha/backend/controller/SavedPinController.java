package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.SavedPin;
import com.wegotcha.backend.dto.SavedPinDTO;
import com.wegotcha.backend.repository.SavedPinRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Places a person saved to use again on the map. Home stays on the profile. */
@RestController
@RequestMapping("/api/v1/users/me/pins")
@RequiredArgsConstructor
public class SavedPinController {
    static final int MAX = 10;

    private final CurrentUser currentUser;
    private final SavedPinRepository pins;

    public record Request(@NotBlank @Size(max = 40) String name, Double lat, Double lng, @Size(max = 255) String landmark) {}

    @GetMapping
    public List<SavedPinDTO> mine() {
        return pins.findByUserIdOrderByNameAscIdAsc(currentUser.requireNonAdmin().getId()).stream().map(SavedPinDTO::from).toList();
    }

    @PostMapping
    public SavedPinDTO add(@Valid @RequestBody Request req) {
        Long me = currentUser.requireNonAdmin().getId();
        GeoUtil.requireValidPin(req.lat(), req.lng(), true);
        if (pins.countByUserId(me) >= MAX) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can save up to " + MAX + " places. Remove one first.");
        }
        String landmark = req.landmark() == null || req.landmark().isBlank() ? null : req.landmark().trim();
        return SavedPinDTO.from(pins.save(SavedPin.builder().userId(me).name(req.name().trim())
                .lat(req.lat()).lng(req.lng()).landmark(landmark).createdAt(ManilaTime.now()).build()));
    }

    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long id) {
        pins.deleteByIdAndUserId(id, currentUser.requireNonAdmin().getId());
    }
}
