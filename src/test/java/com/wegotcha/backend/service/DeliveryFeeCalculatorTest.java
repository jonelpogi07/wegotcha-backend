package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.dto.DeliveryQuoteDTO;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeliveryFeeCalculatorTest {

    @Test
    void feeForDefaults() {
        assertEquals(39, DeliveryFeeCalculator.feeFor(0.0, 39, 2.0, 1));
        assertEquals(39, DeliveryFeeCalculator.feeFor(2.0, 39, 2.0, 1));
        assertEquals(40, DeliveryFeeCalculator.feeFor(2.04, 39, 2.0, 1));
        assertEquals(49, DeliveryFeeCalculator.feeFor(3.0, 39, 2.0, 1));
        assertEquals(69, DeliveryFeeCalculator.feeFor(4.95, 39, 2.0, 1));
        assertEquals(128, DeliveryFeeCalculator.feeFor(10.9, 39, 2.0, 1));
    }

    @Test
    void roundUpTenth() {
        assertEquals(3.1, DeliveryFeeCalculator.roundUpTenth(3.01));
        assertEquals(3.0, DeliveryFeeCalculator.roundUpTenth(3.0));
    }

    private DeliveryFeeCalculator calcWithDistance(double km, boolean estimated) {
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
        RoadDistanceService road = mock(RoadDistanceService.class);
        when(road.distance(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
            .thenReturn(new RoadDistanceService.RoadDistance(km, estimated));
        return new DeliveryFeeCalculator(settings, road);
    }

    @Test
    void quoteRoundsUpAndPrices() {
        DeliveryQuoteDTO q = calcWithDistance(3.04, true).quote(10, 120, 10.1, 120.1);
        assertEquals(3.1, q.getDistanceKm());
        assertTrue(q.isDistanceEstimated());
        assertEquals(50, q.getDeliveryFee());
    }

    @Test
    void quoteAtMaxOkAndJustOverIs409() {
        assertEquals(15.0, calcWithDistance(15.0, false).quote(10, 120, 10.1, 120.1).getDistanceKm());
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> calcWithDistance(15.01, false).quote(10, 120, 10.1, 120.1));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals("Too far for delivery", e.getReason());
    }

    @Test
    void samePinCostsBaseFee() {
        assertEquals(39, calcWithDistance(0.0, false).quote(10, 120, 10, 120).getDeliveryFee());
    }
}
