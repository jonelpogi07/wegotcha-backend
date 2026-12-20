package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.MerchantCategory;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class CreateMerchantRequest {
    @NotBlank @Size(max = 120) private String name;
    @Size(max = 500) private String tagline;
    @Size(max = 1000) private String bannerImage;
    @NotEmpty private List<@NotNull MerchantCategory> categories;
    @NotBlank @Size(max = 120) private String barangay;
    @NotBlank @Size(max = 120) private String city;
    private Boolean isOpen;
    @Min(1) @Max(1440) private Integer prepTimeMin;
    @Min(1) @Max(1440) private Integer prepTimeMax;
    private Double lat;
    private Double lng;
    /** "HH:mm". Defaults to 08:00. */
    @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Opening time must be HH:mm")
    private String openTime;
    /** "HH:mm". Defaults to 21:00. */
    @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Closing time must be HH:mm")
    private String closeTime;
    /** True ignores the open/close window. Defaults to false. */
    private Boolean open24Hours;
    @Size(max = 100) private String gcashAccountName;
    @Size(max = 20) private String gcashNumber;
    @Size(max = 1000) private String gcashQrUrl;
}
