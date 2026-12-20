package com.wegotcha.backend.common;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

public final class ManilaTime {
    public static final ZoneId ZONE_ID = ZoneId.of("Asia/Manila");

    private ManilaTime() {
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE_ID);
    }

    public static LocalDate today() {
        return LocalDate.now(ZONE_ID);
    }
}
