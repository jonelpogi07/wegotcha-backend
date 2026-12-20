package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.RiderVehicleType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class PartnerRiderRequest {
    @Size(max = 1000) private String validIdUrl;
    @NotNull private RiderVehicleType vehicleType;
    @Size(max = 12) private String plateNumber;
    @Size(max = 100) private String gcashAccountName;
    @Size(max = 20) private String gcashNumber;
    @Size(max = 1000) private String gcashQrUrl;
}
