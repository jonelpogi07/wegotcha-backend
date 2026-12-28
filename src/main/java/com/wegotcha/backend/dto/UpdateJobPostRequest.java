package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class UpdateJobPostRequest {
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
    
    @NotNull
    @DecimalMin("0.01")
    private Double amount;
    
    @NotEmpty
    private List<PaymentMethod> paymentMethods;
    
    /** Only older apps send these. The place is the pin; barangay and city belong to a person's profile. */
    private String barangay;
    private String city;
    
    private String landmark;
    
    @NotNull
    private JobTiming timing;
    
    private LocalDateTime scheduledAt;
    
    private String estimatedDuration;

    /** Venue pin; both coordinates together. Omit both to keep the stored place. */
    private Double locationLat;
    private Double locationLng;
    /** True clears the venue ("No fixed place"). */
    private Boolean noVenue;
    
    @jakarta.validation.constraints.Size(max = 4)
    private List<String> images;
    private CardColor cardColor;
    private CardDesign cardDesign;
    
    private Boolean isNegotiable;
}