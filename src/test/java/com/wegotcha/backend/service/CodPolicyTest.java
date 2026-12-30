package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CodStatusDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CodPolicyTest {
    private final MerchantOrderRepository repo = mock(MerchantOrderRepository.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final CodPolicy policy = new CodPolicy(repo, settings);
    private final User client = User.builder().id(9L).build();

    CodPolicyTest() { when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build()); }

    private void delivered(long n) { when(repo.countByClientIdAndStatus(9L, MerchantOrderStatus.DELIVERED)).thenReturn(n); }

    @Test
    void lockedUntilThreeDelivered() {
        delivered(2);
        CodStatusDTO s = policy.status(client, 200);
        assertFalse(s.isUnlocked());
        assertEquals("Complete 1 more paid orders to unlock COD", s.getMessage());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> policy.requireAllowed(client, 200)).getStatusCode().value());
    }

    @Test
    void unlockedAndWithinCapIsAllowedAtTheCap() {
        delivered(3);
        assertDoesNotThrow(() -> policy.requireAllowed(client, 1000));
        assertNull(policy.status(client, 1000).getMessage());
    }

    @Test
    void overCapSaysSo() {
        delivered(3);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> policy.requireAllowed(client, 1001));
        assertEquals("COD is available for orders up to ₱1,000", e.getReason());
    }

    @Test
    void onlyDeliveredOrdersAreCounted() {
        delivered(0);
        policy.status(client, 1);
        verify(repo).countByClientIdAndStatus(9L, MerchantOrderStatus.DELIVERED);
    }

    @Test
    void aClientWhoWasNotThereForACashOrderLosesItForSixMonths() {
        delivered(9);
        java.time.LocalDateTime returned = java.time.LocalDateTime.of(2026, 11, 2, 9, 0);
        when(repo.lastCashReturn(eq(9L), any())).thenReturn(returned);
        assertEquals("Cash on delivery is off until May 2, 2027 because you were not there for a cash order",
            policy.status(client, 100).getMessage());
        assertFalse(policy.status(client, 100).isUnlocked());
    }
}
