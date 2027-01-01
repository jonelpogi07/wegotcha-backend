package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.MerchantOrder;
import com.wegotcha.backend.domain.MerchantOrderStatus;
import com.wegotcha.backend.domain.RiderPaymentMethod;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.wegotcha.backend.domain.MerchantOrderStatus.*;

/** What the phone's delivery progress bar shows. All words are made here; the phone only draws them. */
final class DeliveryProgress {
    static final Set<MerchantOrderStatus> ACTIVE = EnumSet.of(PENDING_MERCHANT, SEARCHING_RIDER, PENDING_PAYMENT, PREPARING, READY_FOR_PICKUP, PICKED_UP);
    private static final List<String> QUIET = List.of("order-searching:", "order-rider-ok:", "order-preparing:", "order-ready:", "order-picked-up:");

    private DeliveryProgress() {}

    /** A client alert the bar already tells, with nothing to do. Clients are linked to /orders, riders and stores are not. */
    static boolean quiet(String eventKey, String link) {
        return eventKey != null && link != null && link.startsWith("/orders/") && QUIET.stream().anyMatch(eventKey::startsWith);
    }

    static Map<String, String> of(MerchantOrder o, boolean rider, String lang) {
        List<MerchantOrderStatus> steps = new ArrayList<>(ACTIVE);
        steps.add(DELIVERED);
        if (o.getPaymentMethod() == RiderPaymentMethod.COD) steps.remove(PENDING_PAYMENT);
        int step = steps.indexOf(o.getStatus()) + 1;
        if (step == 0) return end(o, rider);
        return Map.ofEntries(
                Map.entry("kind", "delivery-progress"),
                Map.entry("order", o.getId().toString()),
                Map.entry("viewer", rider ? "rider" : "client"),
                Map.entry("at", at(o)),
                Map.entry("state", o.getStatus() == DELIVERED ? "done" : "on"),
                Map.entry("title", o.getMerchant().getName() + " · Order #" + o.getId()),
                Map.entry("step", String.valueOf(step)),
                Map.entry("steps", String.valueOf(steps.size())),
                Map.entry("stepText", in(lang, "Step " + step + " of " + steps.size())),
                Map.entry("text", in(lang, text(o, rider))),
                Map.entry("button", in(lang, "Open order")));
    }

    /** Takes the bar away. */
    static Map<String, String> end(MerchantOrder o, boolean rider) {
        return Map.of("kind", "delivery-progress", "order", o.getId().toString(), "viewer", rider ? "rider" : "client",
                "at", at(o), "state", "end");
    }

    /** Messages can arrive in the wrong order; the phone keeps the newest. */
    private static String at(MerchantOrder o) {
        return String.valueOf(o.getUpdatedAt().atZone(ZoneId.of("Asia/Manila")).toInstant().toEpochMilli());
    }

    private static String in(String lang, String text) {
        return "tl".equals(lang) ? NotificationTl.tl(text) : text;
    }

    private static String text(MerchantOrder o, boolean rider) {
        return switch (o.getStatus()) {
            case PENDING_MERCHANT -> "Waiting for the store";
            case SEARCHING_RIDER -> o.getResumeStatus() != null ? "Finding a new rider" : "Finding a rider";
            case PENDING_PAYMENT -> o.getPaymentSubmittedAt() != null
                    ? rider ? "The store is checking the payment" : "The store is checking your payment"
                    : rider ? "Waiting for the client to pay the store" : "Pay the store";
            case PREPARING -> rider ? "Go to the store" : "Preparing your order";
            case READY_FOR_PICKUP -> rider ? "Pick up the order" : "Ready for rider pickup";
            case PICKED_UP -> o.getReturnStartedAt() != null ? rider ? "Bring the order back to the store" : "Going back to the store"
                    : o.getWaitStartedAt() != null ? rider ? "Wait for the client at the pin" : "Your rider is here"
                    : rider ? "Go to the client" : "Rider is on the way";
            default -> "Delivered";
        };
    }
}
