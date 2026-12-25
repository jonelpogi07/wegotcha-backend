package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.User;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MerchantMapperTest {
    @Test
    void storeWithoutGcashIsNotShownAsTakingOrders() {
        Merchant store = Merchant.builder().id(1L).owner(User.builder().id(2L).build()).open24Hours(true).build();
        assertFalse(MerchantMapper.toDto(store, false).getAcceptingOrders());
        assertFalse(MerchantMapper.toDto(store, false).getCanReceivePayment());

        store.getOwner().setGcashAccountName("Ana");
        store.getOwner().setGcashNumber("test-number");
        store.getOwner().setGcashQrUrl("https://example.test/qr.png");
        assertTrue(MerchantMapper.toDto(store, false).getAcceptingOrders());
        assertNull(MerchantMapper.toDto(store, false).getGcashNumber());
        assertEquals("test-number", MerchantMapper.toDto(store, true, true).getGcashNumber());
    }
}
