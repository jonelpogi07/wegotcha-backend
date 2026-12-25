package com.wegotcha.backend.dto;

import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class UpdateGcashRequest {
    private String accountName;
    private String number;
    private String qrUrl;
}
