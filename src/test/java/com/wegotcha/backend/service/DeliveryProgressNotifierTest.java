package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeliveryProgressNotifierTest {
    private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);
    private final PushService push = mock(PushService.class);
    private final DeliveryProgressNotifier notifier = new DeliveryProgressNotifier(orders, push);

    private final MerchantOrder order = MerchantOrder.builder().id(9L).status(MerchantOrderStatus.PREPARING)
            .paymentMethod(RiderPaymentMethod.COD).merchant(Merchant.builder().name("Nena").build())
            .client(User.builder().id(7L).build())
            .rider(PartnerRider.builder().id(3L).user(User.builder().id(8L).build()).build()).build();

    @SuppressWarnings("unchecked")
    private Map<String, String> sentTo(Long userId) {
        ArgumentCaptor<Function<String, Map<String, String>>> c = ArgumentCaptor.forClass(Function.class);
        verify(push).sendProgress(eq(userId), c.capture());
        return c.getValue().apply(null);
    }

    @Test
    void aChangedOrderGoesToTheClientAndTheRider() {
        when(orders.findForProgress(9L)).thenReturn(Optional.of(order));
        notifier.onChanged(new OrderSaved.OrderChanged(9L, null));
        assertEquals("Preparing your order", sentTo(7L).get("text"));
        assertEquals("Go to the store", sentTo(8L).get("text"));
    }

    @Test
    void theRiderWhoLeftLosesTheBar() {
        order.setRider(null);
        order.setStatus(MerchantOrderStatus.SEARCHING_RIDER);
        when(orders.findForProgress(9L)).thenReturn(Optional.of(order));
        notifier.onChanged(new OrderSaved.OrderChanged(9L, 8L));
        assertEquals("end", sentTo(8L).get("state"));
        assertEquals("rider", sentTo(8L).get("viewer"));
        assertEquals("on", sentTo(7L).get("state"));
    }

    @Test
    void aPhoneThatJustSignedInGetsOnlyItsOwnSide() {
        when(orders.findActiveForProgress(8L)).thenReturn(List.of(order));
        notifier.resend(8L);
        assertEquals("Go to the store", sentTo(8L).get("text"));
        verify(push, never()).sendProgress(eq(7L), any());
    }
}
