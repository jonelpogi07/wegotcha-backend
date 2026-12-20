package com.wegotcha.backend.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ServiceFeeTest {
    @Test
    void roundsUpToAWholeNumberAndDefaultsToTenPercent() {
        assertEquals(46, ServiceFee.amount(455.5, 10));
        assertEquals(46, ServiceFee.amount(455.5, null));
        assertEquals(0, ServiceFee.amount(0, 10));
        assertEquals(0, ServiceFee.amount(100, 0));
        assertEquals(5, ServiceFee.amount(45.55, 10));
        assertEquals(10, ServiceFee.percent(null));
        assertEquals(7, ServiceFee.percent(7));
    }
}
