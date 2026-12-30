package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.SavedKind;
import com.wegotcha.backend.dto.FavoriteDTO;
import com.wegotcha.backend.service.FavoriteService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/favorites")
@RequiredArgsConstructor
public class FavoriteController {
    private final FavoriteService favorites;
    private final CurrentUser currentUser;

    @GetMapping
    public List<FavoriteDTO> list(@RequestParam(defaultValue = "false") boolean all) {
        List<FavoriteDTO> saved = favorites.list(currentUser.requireNonAdmin());
        // Apps that do not ask for all kinds are older and cannot show gigs and gigsters.
        return all ? saved : saved.stream().filter(f -> f.kind() != SavedKind.GIG && f.kind() != SavedKind.GIGSTER).toList();
    }

    @PutMapping("/{kind}/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@PathVariable SavedKind kind, @PathVariable Long id) {
        favorites.save(currentUser.requireNonAdmin(), kind, id);
    }

    @DeleteMapping("/{kind}/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable SavedKind kind, @PathVariable Long id) {
        favorites.remove(currentUser.requireNonAdmin(), kind, id);
    }
}
