package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.GigCoinTransaction;
import com.wegotcha.backend.domain.TransactionType;

import java.time.LocalDateTime;

/** One line of the user's GigCoin history; amount is negative for a deduction. */
public record WalletTransactionDTO(Long id, TransactionType type, Integer amount, Integer balanceAfter,
                                   String description, LocalDateTime createdAt) {
    public static WalletTransactionDTO of(GigCoinTransaction t) {
        return new WalletTransactionDTO(t.getId(), t.getType(), t.getAmount(), t.getBalanceAfter(), t.getDescription(), t.getCreatedAt());
    }
}
