package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.MerchantOrderStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;

import static com.wegotcha.backend.domain.MerchantOrderStatus.*;

/** Allowed status moves per order type; every service transition goes through {@link #require}. */
public final class OrderTransitions {
    private OrderTransitions() {}

    public static final Map<MerchantOrderStatus, Set<MerchantOrderStatus>> MERCHANT = Map.of(
        PENDING_MERCHANT, Set.of(SEARCHING_RIDER, REJECTED_BY_MERCHANT, EXPIRED, CANCELLED),
        SEARCHING_RIDER, Set.of(PENDING_PAYMENT, PREPARING, READY_FOR_PICKUP, EXPIRED, CANCELLED),
        PENDING_PAYMENT, Set.of(PREPARING, SEARCHING_RIDER, CANCELLED),
        PREPARING, Set.of(READY_FOR_PICKUP, SEARCHING_RIDER),
        READY_FOR_PICKUP, Set.of(PICKED_UP, SEARCHING_RIDER),
        PICKED_UP, Set.of(DELIVERED),
        DELIVERED, Set.of(), REJECTED_BY_MERCHANT, Set.of(), CANCELLED, Set.of(), EXPIRED, Set.of());

    public static <S> void require(Map<S, Set<S>> map, S from, S to) {
        if (!map.getOrDefault(from, Set.of()).contains(to)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This order can't move from " + from + " to " + to);
        }
    }
}
