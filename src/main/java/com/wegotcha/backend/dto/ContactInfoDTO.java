package com.wegotcha.backend.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ContactInfoDTO {
    private String phoneNumber;
    private String viberNumber;
    private String whatsappNumber;
    private String messengerUsername;
    private String telegram;
    /** The hired person's GCash, only while the gig is in progress. */
    private String gcashAccountName;
    private String gcashNumber;
    private String gcashQrUrl;
}