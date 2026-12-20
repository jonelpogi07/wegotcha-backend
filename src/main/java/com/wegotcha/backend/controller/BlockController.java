package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.UserSummaryDTO;
import com.wegotcha.backend.service.BlockService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/blocks")
@RequiredArgsConstructor
public class BlockController {
    private final BlockService blockService;
    private final CurrentUser currentUser;

    @GetMapping
    public List<UserSummaryDTO> list() {
        return blockService.listBlocked(currentUser.requireNonAdmin());
    }

    @PostMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(@PathVariable Long userId) {
        User me = currentUser.requireNonAdmin();
        blockService.block(me, userId);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(@PathVariable Long userId) {
        User me = currentUser.requireNonAdmin();
        blockService.unblock(me, userId);
    }
}
