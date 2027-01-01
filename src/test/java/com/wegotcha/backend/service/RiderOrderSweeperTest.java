package com.wegotcha.backend.service;

import com.wegotcha.backend.repository.MerchantOrderRepository;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class RiderOrderSweeperTest {
    private final RiderOrderTimeoutService rules = mock(RiderOrderTimeoutService.class);
    private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);
    private final RiderOrderSweeper sweeper = new RiderOrderSweeper(rules, orders);

    @Test
    void leavesTheDatabaseAloneWhileNoOrderIsWaiting() {
        sweeper.everyMinute(); // the first run after a start always looks
        clearInvocations(rules, orders);
        sweeper.everyMinute();
        verifyNoInteractions(rules, orders);
    }

    @Test
    void looksEveryMinuteWhileAnOrderWaits() {
        when(orders.hasOrderWithDeadline()).thenReturn(true);
        sweeper.everyMinute();
        sweeper.everyMinute();
        verify(rules, times(2)).expireMerchantSilent();
    }

    @Test
    void anOrderChangeWakesItAgain() {
        sweeper.everyMinute();
        sweeper.onOrderChanged(new OrderSaved.OrderChanged(1L, null));
        sweeper.everyMinute();
        verify(rules, times(2)).expireMerchantSilent();
    }

    /** An order committed while the check runs must not be forgotten. */
    @Test
    void keepsAnOrderThatArrivesDuringTheCheck() {
        when(orders.hasOrderWithDeadline()).thenAnswer(i -> { sweeper.onOrderChanged(new OrderSaved.OrderChanged(1L, null)); return false; });
        sweeper.everyMinute();
        sweeper.everyMinute();
        verify(rules, times(2)).expireMerchantSilent();
    }

    @Test
    void triesAgainAfterTheDatabaseFailed() {
        when(orders.hasOrderWithDeadline()).thenThrow(new IllegalStateException("down")).thenReturn(false);
        sweeper.everyMinute();
        sweeper.everyMinute();
        verify(rules, times(2)).expireMerchantSilent();
    }
}
