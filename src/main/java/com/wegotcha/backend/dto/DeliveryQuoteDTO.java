package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class DeliveryQuoteDTO {
    double distanceKm;
    boolean distanceEstimated;
    int deliveryFee;
}
