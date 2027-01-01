package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.MerchantOrder;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Moves the delivery progress bar on the client's and the rider's phone whenever an order is saved. */
@Component
@RequiredArgsConstructor
public class DeliveryProgressNotifier {
    private final MerchantOrderRepository orders;
    private final PushService push;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onChanged(OrderSaved.OrderChanged e) {
        orders.findForProgress(e.orderId()).ifPresent(o -> {
            if (e.formerRiderUserId() != null) push.sendProgress(e.formerRiderUserId(), lang -> DeliveryProgress.end(o, true));
            send(o, o.getClient().getId(), false);
            if (o.getRider() != null) send(o, o.getRider().getUser().getId(), true);
        });
    }

    /** For a phone that just signed in or got the app with the bar: its running orders show at once. */
    @Async
    public void resend(Long userId) {
        for (MerchantOrder o : orders.findActiveForProgress(userId)) send(o, userId, !userId.equals(o.getClient().getId()));
    }

    private void send(MerchantOrder o, Long userId, boolean rider) {
        push.sendProgress(userId, lang -> DeliveryProgress.of(o, rider, lang));
    }
}
