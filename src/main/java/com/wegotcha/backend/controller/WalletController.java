package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.dto.WalletTransactionDTO;
import com.wegotcha.backend.repository.GigCoinTransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/wallet")
@RequiredArgsConstructor
public class WalletController {
    private final GigCoinTransactionRepository ledgerRepo;
    private final CurrentUser currentUser;

    @GetMapping("/transactions")
    public Page<WalletTransactionDTO> transactions(@RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        Long userId = currentUser.requireNonAdmin().getId();
        // Entries of one action can share a timestamp, so the id decides their order.
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50),
            Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        return ledgerRepo.findByUserId(userId, pageable).map(WalletTransactionDTO::of);
    }
}
