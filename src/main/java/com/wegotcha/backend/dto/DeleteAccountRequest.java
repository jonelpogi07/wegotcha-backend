package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DeleteAccountRequest {
    private String password;
    /** The user agrees to lose their remaining GigCoins. GigCoins are never refunded or cashed out. */
    private boolean forfeitGigCoins;
}
