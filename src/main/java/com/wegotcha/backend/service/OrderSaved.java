package com.wegotcha.backend.service;

import jakarta.persistence.PostPersist;
import jakarta.persistence.PostUpdate;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;

/** Tells RiderOrderSweeper that an order moved. Like AdminAlerts it must not use a repository. */
@RequiredArgsConstructor
public class OrderSaved {
    public record OrderChanged() {}

    private final ApplicationEventPublisher publisher;

    @PostPersist
    @PostUpdate
    void saved(Object order) {
        publisher.publishEvent(new OrderChanged());
    }
}
