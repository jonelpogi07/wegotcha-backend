package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.BusinessKind;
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
    public List<FavoriteDTO> list() {
        return favorites.list(currentUser.requireNonAdmin());
    }

    @PutMapping("/{kind}/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@PathVariable BusinessKind kind, @PathVariable Long id) {
        favorites.save(currentUser.requireNonAdmin(), kind, id);
    }

    @DeleteMapping("/{kind}/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable BusinessKind kind, @PathVariable Long id) {
        favorites.remove(currentUser.requireNonAdmin(), kind, id);
    }
}
