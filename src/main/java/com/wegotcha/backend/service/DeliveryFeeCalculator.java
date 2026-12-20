package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.dto.DeliveryQuoteDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class DeliveryFeeCalculator {
    private final SystemSettingsService settingsService;
    private final RoadDistanceService roadDistance;

    public DeliveryQuoteDTO quote(double fromLat, double fromLng, double toLat, double toLng) {
        SystemSettings s = settingsService.getOrCreate();
        RoadDistanceService.RoadDistance d = roadDistance.distance(fromLat, fromLng, toLat, toLng);
        // Math.max keeps a -0.0 (or a negative rounding artefact) out of the quote.
        double km = roundUpTenth(Math.max(0, d.km()));
        if (km > s.getRiderMaxKm()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Too far for delivery");
        }
        return DeliveryQuoteDTO.builder()
            .distanceKm(km)
            .distanceEstimated(d.estimated())
            .deliveryFee(feeFor(km, s.getRiderBaseFee(), s.getRiderBaseKm(), s.getRiderFeePerTenthKm()))
            .build();
    }

    public static int feeFor(double km, int base, double baseKm, int perTenth) {
        if (km <= baseKm) return base;
        return base + (int) Math.ceil((km - baseKm) * 10 - 1e-9) * perTenth;
    }

    public static double roundUpTenth(double km) {
        return Math.ceil(km * 10 - 1e-9) / 10;
    }
}
