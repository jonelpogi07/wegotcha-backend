package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.JobTiming;
import com.wegotcha.backend.domain.PaymentMethod;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class CreateServiceGigRequest {
    @NotNull private Long providerId;
    @NotEmpty private List<@NotNull Long> packageIds;
    @NotEmpty private List<PaymentMethod> paymentMethods;
    /** Only older apps send these. The place is the pin; barangay and city belong to a person's profile. */
    private String barangay;
    private String city;
    private String landmark;
    /** Venue pin: where the service happens. Defaults to the poster's home pin. */
    private Double locationLat;
    private Double locationLng;
    @NotNull private JobTiming timing;
    private LocalDateTime scheduledAt;
    private String estimatedDuration;
    private Boolean isNegotiable;
}
