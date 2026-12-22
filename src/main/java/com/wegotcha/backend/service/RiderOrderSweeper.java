package com.wegotcha.backend.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Scheduler only: each rule runs in its own transaction (through the service proxy) and a failing rule can't stop the rest. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RiderOrderSweeper {
    private final RiderOrderTimeoutService rules;

    @Scheduled(fixedDelay = 60_000)
    public void sweep() {
        run("expireMerchantSilent", rules::expireMerchantSilent);
        run("releaseUnpaid", rules::releaseUnpaid);
        run("expireNoRider", rules::expireNoRider);
        run("widenRing", rules::widenRing);
        run("flagUnconfirmed", rules::flagUnconfirmed);
        run("autoConfirmDelivered", rules::autoConfirmDelivered);
        run("flagStale", rules::flagStale);
        run("flagUnpaidRiderFees", rules::flagUnpaidRiderFees);
    }

    private static void run(String name, java.util.function.IntSupplier rule) {
        try {
            rule.getAsInt();
        } catch (RuntimeException e) {
            log.error("Rider order sweep rule {} failed", name, e);
        }
    }
}
