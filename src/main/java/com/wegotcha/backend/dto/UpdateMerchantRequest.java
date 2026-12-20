package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.MerchantCategory;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class UpdateMerchantRequest {
    @NotBlank @Size(max = 120) private String name;
    @Size(max = 500) private String tagline;
    @Size(max = 1000) private String bannerImage;
    @NotEmpty private List<@NotNull MerchantCategory> categories;
    @NotBlank @Size(max = 120) private String barangay;
    @NotBlank @Size(max = 120) private String city;
    @NotNull private Boolean isOpen;
    @NotNull @Min(1) @Max(1440) private Integer prepTimeMin;
    @NotNull @Min(1) @Max(1440) private Integer prepTimeMax;
    private Double lat;
    private Double lng;
    /** "HH:mm". Omitted keeps the stored time. */
    @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Opening time must be HH:mm")
    private String openTime;
    /** "HH:mm". Omitted keeps the stored time. */
    @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Closing time must be HH:mm")
    private String closeTime;
    /** True ignores the open/close window. Omitted keeps the stored value. */
    private Boolean open24Hours;
    /** Omitted keeps the stored value; a blank string clears it. */
    @Size(max = 100) private String gcashAccountName;
    @Size(max = 20) private String gcashNumber;
    @Size(max = 1000) private String gcashQrUrl;
}
