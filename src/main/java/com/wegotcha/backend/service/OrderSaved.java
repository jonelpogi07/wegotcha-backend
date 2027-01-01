package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.MerchantOrder;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostUpdate;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;

/** Tells RiderOrderSweeper and DeliveryProgressNotifier that an order moved. Like AdminAlerts it must not use a repository. */
@RequiredArgsConstructor
public class OrderSaved {
    public record OrderChanged(Long orderId, Long formerRiderUserId) {}

    private final ApplicationEventPublisher publisher;

    @PostPersist
    @PostUpdate
    void saved(MerchantOrder order) {
        publisher.publishEvent(new OrderChanged(order.getId(), order.getFormerRiderUserId()));
    }
}
