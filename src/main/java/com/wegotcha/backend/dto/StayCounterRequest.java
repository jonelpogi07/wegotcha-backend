package com.wegotcha.backend.dto;

import lombok.Getter;
import lombok.Setter;

/** counterRound is the round the caller last saw; when sent, a mismatch means the offer changed (409). */
@Getter
@Setter
public class StayCounterRequest {
    private Double totalPrice;
    private String note;
    private Integer counterRound;
}
