package com.wegotcha.backend.service;

import com.wegotcha.backend.repository.MerchantOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Scheduler only: each rule runs in its own transaction (through the service proxy) and a failing rule can't stop the rest. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RiderOrderSweeper {
    private final RiderOrderTimeoutService rules;
    private final MerchantOrderRepository orders;
    /** True while an order may have a deadline in minutes. Off, this class leaves the database alone so it can sleep. */
    private volatile boolean watching = true;

    @TransactionalEventListener(fallbackExecution = true)
    public void onOrderChanged(OrderSaved.OrderChanged e) {
        watching = true;
    }

    @Scheduled(fixedDelay = 60_000)
    public void everyMinute() {
        if (!watching) return;
        watching = false; // before looking, so an order saved meanwhile turns it on again
        sweep();
        try {
            if (orders.hasOrderWithDeadline()) watching = true;
        } catch (RuntimeException e) {
            watching = true;
            log.error("Could not look for waiting orders", e);
        }
    }

    /** Also the rules counted in hours, for orders already past their minutes. */
    @Scheduled(fixedRate = 1_800_000, initialDelay = 1_800_000)
    public void sweep() {
        run("expireMerchantSilent", rules::expireMerchantSilent);
        run("remindUnpaid", rules::remindUnpaid);
        run("cancelUnpaid", rules::cancelUnpaid);
        run("expireNoRider", rules::expireNoRider);
        run("closeRiderJobs", rules::closeRiderJobs);
        run("widenRing", rules::widenRing);
        run("flagUnconfirmed", rules::flagUnconfirmed);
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
