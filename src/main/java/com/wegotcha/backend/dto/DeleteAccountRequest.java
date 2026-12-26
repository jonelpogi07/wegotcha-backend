package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DeleteAccountRequest {
    private String password;
    /** Instead of the password, for someone who joined with Google. */
    private String googleIdToken;
    /** The user agrees to lose their remaining GigCoins. GigCoins are never refunded or cashed out. */
    private boolean forfeitGigCoins;
}
