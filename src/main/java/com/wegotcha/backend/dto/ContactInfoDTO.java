package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ContactInfoDTO {
    private String phoneNumber;
    private String viberNumber;
    private String messengerUsername;
}