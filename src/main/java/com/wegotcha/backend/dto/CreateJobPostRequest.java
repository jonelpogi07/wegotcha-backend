package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateJobPostRequest {
    @NotBlank
    @Size(max = 200)
    private String title;
    
    @NotBlank
    @Size(max = 2000)
    private String description;
    
    @NotNull
    private JobCategory category;
    
    @NotNull
    private CompensationType compensationType;
    
    @NotNull(message = "Please enter a rate or budget.")
    @DecimalMin(value = "0.01", message = "Rate or budget must be at least 0.01.")
    private Double amount;
    
    @NotEmpty
    private List<PaymentMethod> paymentMethods;
    
    /** Only older apps send these. The place is the pin; barangay and city belong to a person's profile. */
    private String barangay;
    private String city;
    
    private String landmark;

    /** Venue pin: optional. Blank for a remote or flexible gig; defaults to the poster's home pin. */
    private Double locationLat;
    private Double locationLng;
    /** True saves no venue ("No fixed place") instead of falling back to the home pin. */
    private Boolean noVenue;

    @NotNull
    private JobTiming timing;
    
    private LocalDateTime scheduledAt;
    
    private String estimatedDuration;
    
    @jakarta.validation.constraints.Size(max = 4)
    private List<String> images;
    private CardColor cardColor;
    private CardDesign cardDesign;
    
    private Boolean isNegotiable;
}