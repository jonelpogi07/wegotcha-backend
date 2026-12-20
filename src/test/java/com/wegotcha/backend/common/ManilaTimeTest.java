package com.wegotcha.backend.common;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManilaTimeTest {
    @Test
    void clockUsesManilaRegardlessOfJvmDefaultZone() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            Instant before = Instant.now();
            LocalDateTime manilaNow = ManilaTime.now();
            Instant after = Instant.now();

            assertTrue(Duration.between(before, manilaNow.atZone(ManilaTime.ZONE_ID).toInstant()).abs().toMillis() < 1000);
            assertTrue(Duration.between(after, manilaNow.atZone(ManilaTime.ZONE_ID).toInstant()).abs().toMillis() < 1000);
            assertEquals(LocalDate.now(ManilaTime.ZONE_ID), ManilaTime.today());
        } finally {
            TimeZone.setDefault(original);
        }
    }
}
