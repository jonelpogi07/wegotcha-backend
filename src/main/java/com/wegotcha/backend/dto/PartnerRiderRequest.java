package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.RiderVehicleType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class PartnerRiderRequest {
    @NotNull private RiderVehicleType vehicleType;
    @Size(max = 12) private String plateNumber;
}
