package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.RiderPaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/** Deliver-now only: no timing or schedule. The delivery fee is computed server-side from road distance. */
@Getter
@Setter
public class CreateMerchantOrderRequest {
    @NotNull private Long merchantId;
    @NotEmpty @Valid private List<CreateOrderItemRequest> items;
    @NotNull private RiderPaymentMethod paymentMethod;
    /** Only older apps send these. The place is the pin; barangay and city belong to a person's profile. */
    private String barangay;
    private String city;
    private String landmark;
    @Valid @NotNull private PinDTO dropoff;
}
