package com.wegotcha.backend.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PushCategoryTest {

    @Test
    void forTypeMapsEveryNotificationType() {
        assertEquals(PushCategory.CHAT, PushCategory.forType("CHAT"));
        assertEquals(PushCategory.RIDER_JOBS, PushCategory.forType("RIDER_JOB"));
        assertEquals(PushCategory.RIDER_JOBS, PushCategory.forType("NEARBY_DELIVERY"));
        assertEquals(PushCategory.MY_GIGS, PushCategory.forType("APPLICATION"));
        assertEquals(PushCategory.MY_GIGS, PushCategory.forType("OFFER"));
        assertEquals(PushCategory.MY_GIGS, PushCategory.forType("GIG"));
        assertEquals(PushCategory.ORDERS, PushCategory.forType("ORDER"));
        assertEquals(PushCategory.ORDERS, PushCategory.forType("SERVICE"));
        assertEquals(PushCategory.ORDERS, PushCategory.forType("STAY"));
        assertEquals(PushCategory.WALLET, PushCategory.forType("WALLET"));
        assertEquals(PushCategory.NEARBY_GIGS, PushCategory.forType("NEARBY_GIG"));
        assertEquals(PushCategory.ACCOUNT, PushCategory.forType("ACCOUNT"));
        assertEquals(PushCategory.ACCOUNT, PushCategory.forType("REPORT"));
        for (NotificationType type : NotificationType.values()) {
            assertNotNull(PushCategory.forType(type.name()));
        }
    }

    @Test
    void unknownAndNullMapToAccount() {
        assertEquals(PushCategory.ACCOUNT, PushCategory.forType(null));
        assertEquals(PushCategory.ACCOUNT, PushCategory.forType("NEW_THING"));
    }

    @Test
    void idsMatchContract() {
        assertEquals("chat", PushCategory.CHAT.id());
        assertEquals("rider-jobs", PushCategory.RIDER_JOBS.id());
        assertEquals("my-gigs", PushCategory.MY_GIGS.id());
        assertEquals("orders", PushCategory.ORDERS.id());
        assertEquals("wallet", PushCategory.WALLET.id());
        assertEquals("nearby-gigs", PushCategory.NEARBY_GIGS.id());
        assertEquals("account", PushCategory.ACCOUNT.id());
    }

    @Test
    void fromIdRejectsUnknown() {
        assertTrue(PushCategory.fromId("x").isEmpty());
        assertTrue(PushCategory.fromId(null).isEmpty());
        assertEquals(PushCategory.RIDER_JOBS, PushCategory.fromId("rider-jobs").orElseThrow());
    }
}
