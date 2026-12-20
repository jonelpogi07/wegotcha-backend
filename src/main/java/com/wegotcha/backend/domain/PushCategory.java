package com.wegotcha.backend.domain;

import java.util.Arrays;
import java.util.Optional;

/** Notification push categories shared with the mobile app; the id is also the Android channel id. */
public enum PushCategory {
    CHAT("chat"),
    RIDER_JOBS("rider-jobs"),
    MY_GIGS("my-gigs"),
    ORDERS("orders"),
    WALLET("wallet"),
    NEARBY_GIGS("nearby-gigs"),
    ACCOUNT("account");

    private final String id;

    PushCategory(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static PushCategory forType(String notificationType) {
        if (notificationType == null) return ACCOUNT;
        return switch (notificationType) {
            case "CHAT" -> CHAT;
            case "RIDER_JOB", "NEARBY_DELIVERY" -> RIDER_JOBS;
            case "APPLICATION", "OFFER", "GIG" -> MY_GIGS;
            case "ORDER", "SERVICE", "STAY" -> ORDERS;
            case "WALLET" -> WALLET;
            case "NEARBY_GIG" -> NEARBY_GIGS;
            default -> ACCOUNT;
        };
    }

    public static Optional<PushCategory> fromId(String id) {
        if (id == null) return Optional.empty();
        return Arrays.stream(values()).filter(c -> c.id.equals(id)).findFirst();
    }
}
