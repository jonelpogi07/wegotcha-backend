package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateCatalogPartnerModerationRequest {
    @NotNull
    private Boolean isVerified;
    @NotNull
    private Boolean isActive;
}
