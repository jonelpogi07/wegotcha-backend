package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.wegotcha.backend.domain.MerchantOrderStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryProgressTest {
    private static MerchantOrder order(MerchantOrderStatus status, RiderPaymentMethod pay) {
        return MerchantOrder.builder().id(1040L).status(status).paymentMethod(pay)
                .merchant(Merchant.builder().name("Aling Nena").build()).build();
    }

    private static List<String> texts(boolean rider, RiderPaymentMethod pay, MerchantOrderStatus... steps) {
        return Stream.of(steps).map(s -> DeliveryProgress.of(order(s, pay), rider, null))
                .map(m -> m.get("step") + "/" + m.get("steps") + " " + m.get("text")).toList();
    }

    @Test
    void theClientSeesEveryStepOfAGcashOrder() {
        assertEquals(List.of("1/7 Waiting for the store", "2/7 Finding a rider", "3/7 Pay the store", "4/7 Preparing your order",
                        "5/7 Ready for rider pickup", "6/7 Rider is on the way", "7/7 Delivered"),
                texts(false, RiderPaymentMethod.ONLINE_PAYMENT, PENDING_MERCHANT, SEARCHING_RIDER, PENDING_PAYMENT, PREPARING, READY_FOR_PICKUP, PICKED_UP, DELIVERED));
    }

    @Test
    void cashOrdersSkipThePaymentStep() {
        assertEquals(List.of("2/6 Finding a rider", "3/6 Preparing your order", "5/6 Rider is on the way", "6/6 Delivered"),
                texts(false, RiderPaymentMethod.COD, SEARCHING_RIDER, PREPARING, PICKED_UP, DELIVERED));
    }

    @Test
    void theRiderSeesTheNextTask() {
        assertEquals(List.of("3/7 Waiting for the client to pay the store", "4/7 Go to the store", "5/7 Pick up the order", "6/7 Go to the client", "7/7 Delivered"),
                texts(true, RiderPaymentMethod.ONLINE_PAYMENT, PENDING_PAYMENT, PREPARING, READY_FOR_PICKUP, PICKED_UP, DELIVERED));
    }

    @Test
    void paidWaitingAndReturningHaveTheirOwnWords() {
        MerchantOrder o = order(PENDING_PAYMENT, RiderPaymentMethod.ONLINE_PAYMENT);
        o.setPaymentSubmittedAt(ManilaTime.now());
        assertEquals("The store is checking your payment", DeliveryProgress.of(o, false, null).get("text"));
        assertEquals("The store is checking the payment", DeliveryProgress.of(o, true, null).get("text"));

        o = order(PICKED_UP, RiderPaymentMethod.COD);
        o.setWaitStartedAt(ManilaTime.now());
        assertEquals("Your rider is here", DeliveryProgress.of(o, false, null).get("text"));
        assertEquals("Wait for the client at the pin", DeliveryProgress.of(o, true, null).get("text"));
        o.setReturnStartedAt(ManilaTime.now());
        assertEquals("Going back to the store", DeliveryProgress.of(o, false, null).get("text"));
        assertEquals("Bring the order back to the store", DeliveryProgress.of(o, true, null).get("text"));

        o = order(SEARCHING_RIDER, RiderPaymentMethod.COD);
        o.setResumeStatus(PREPARING);
        assertEquals("Finding a new rider", DeliveryProgress.of(o, false, null).get("text"));
    }

    @Test
    void theStateSaysWhenTheBarGoesAway() {
        assertEquals("on", DeliveryProgress.of(order(PREPARING, RiderPaymentMethod.COD), false, null).get("state"));
        assertEquals("done", DeliveryProgress.of(order(DELIVERED, RiderPaymentMethod.COD), false, null).get("state"));
        for (MerchantOrderStatus s : List.of(REJECTED_BY_MERCHANT, CANCELLED, EXPIRED))
            assertEquals("end", DeliveryProgress.of(order(s, RiderPaymentMethod.COD), false, null).get("state"), s.name());
    }

    @Test
    void everyTextIsInTagalogToo() {
        for (boolean rider : new boolean[]{true, false})
            for (MerchantOrderStatus s : List.of(PENDING_MERCHANT, SEARCHING_RIDER, PENDING_PAYMENT, PREPARING, READY_FOR_PICKUP, PICKED_UP, DELIVERED))
                for (int extra = 0; extra < 3; extra++) {
                    MerchantOrder o = order(s, RiderPaymentMethod.ONLINE_PAYMENT);
                    if (extra > 0) { o.setPaymentSubmittedAt(ManilaTime.now()); o.setWaitStartedAt(ManilaTime.now()); o.setResumeStatus(PREPARING); }
                    if (extra > 1) o.setReturnStartedAt(ManilaTime.now());
                    Map<String, String> en = DeliveryProgress.of(o, rider, null), tl = DeliveryProgress.of(o, rider, "tl");
                    for (String k : List.of("text", "stepText", "button")) assertNotEquals(en.get(k), tl.get(k), en.get(k));
                }
        Map<String, String> m = DeliveryProgress.of(order(PICKED_UP, RiderPaymentMethod.COD), false, null);
        assertEquals("Aling Nena · Order #1040", m.get("title"));
        assertEquals("Step 5 of 6", m.get("stepText"));
        assertEquals("Open order", m.get("button"));
        assertEquals("1040", m.get("order"));
        assertEquals("client", m.get("viewer"));
        assertEquals("delivery-progress", m.get("kind"));
    }

    @Test
    void onlyStepsThatNeedNothingFromTheClientAreQuiet() {
        for (String key : List.of("order-searching:1", "order-rider-ok:1:x", "order-preparing:1", "order-ready:1", "order-picked-up:1"))
            assertTrue(DeliveryProgress.quiet(key, "/orders/1"), key);
        for (String key : List.of("order-rider:1:x", "order-waiting:1", "order-cancelled:1", "order-returning:1", "order-delivered:1", "order-notreceived:1"))
            assertFalse(DeliveryProgress.quiet(key, "/orders/1"), key);
        // The rider must go and get it, and the store has no bar.
        assertFalse(DeliveryProgress.quiet("order-ready:1", "/rider"));
        assertFalse(DeliveryProgress.quiet("order-picked-up:1", "/merchant-orders"));
        assertFalse(DeliveryProgress.quiet(null, null));
    }
}
