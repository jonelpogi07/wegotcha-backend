package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class ChatClosureTest {
    private static final LocalDateTime END = LocalDateTime.of(2026, 12, 13, 10, 0);

    private static JobPost job(JobStatus s, LocalDateTime updated) {
        return JobPost.builder().status(s).updatedAt(updated).build();
    }

    private static Application app(JobPost j, ApplicationStatus s, LocalDateTime changed) {
        Application a = Application.builder().job(j).createdAt(END.minusDays(5)).build();
        a.setStatus(s);
        a.setStatusChangedAt(changed);
        return a;
    }

    @Test
    void closesAtExactlySixHoursNotBefore() {
        assertNull(ChatClosure.closedAt(END, END.plusHours(6).minusSeconds(1)));
        assertEquals(END.plusHours(6), ChatClosure.closedAt(END, END.plusHours(6)));
        assertEquals(END.plusHours(6), ChatClosure.closedAt(END, END.plusHours(7)));
        assertNull(ChatClosure.closedAt(null, END.plusDays(30)));
    }

    @Test
    void applicationEndsWhenJobCompletedOrCancelled() {
        assertEquals(END, ChatClosure.endedAt(app(job(JobStatus.COMPLETED, END), ApplicationStatus.ACCEPTED, null)));
        assertEquals(END, ChatClosure.endedAt(app(job(JobStatus.CANCELLED, END), ApplicationStatus.PENDING, null)));
    }

    @Test
    void applicationEndsWhenRejectedOrCancelledUsingStatusChangedAt() {
        JobPost open = job(JobStatus.OPEN, END.minusDays(9));
        assertEquals(END, ChatClosure.endedAt(app(open, ApplicationStatus.REJECTED, END)));
        assertEquals(END, ChatClosure.endedAt(app(open, ApplicationStatus.CANCELLED, END)));
        // legacy row with no stamp falls back to createdAt
        assertEquals(END.minusDays(5), ChatClosure.endedAt(app(open, ApplicationStatus.REJECTED, null)));
    }

    @Test
    void activeWorkIsNeverEnded() {
        for (ApplicationStatus s : new ApplicationStatus[]{ApplicationStatus.INVITED, ApplicationStatus.PENDING,
                ApplicationStatus.SCREENING, ApplicationStatus.OFFERED, ApplicationStatus.ACCEPTED}) {
            assertNull(ChatClosure.endedAt(app(job(JobStatus.IN_PROGRESS, END), s, END)), s.name());
            assertNull(ChatClosure.endedAt(app(job(JobStatus.OPEN, END), s, END)), s.name());
        }
    }

    @Test
    void settingTheStatusStampsTheChangeOnlyWhenItChanges() {
        Application a = Application.builder().status(ApplicationStatus.PENDING).build();
        a.setStatus(ApplicationStatus.PENDING);
        assertNull(a.getStatusChangedAt());
        a.setStatus(ApplicationStatus.REJECTED);
        assertNotNull(a.getStatusChangedAt());
    }

    private static StayBooking stay(StayStatus s) {
        return StayBooking.builder().status(s).completedAt(END.plusHours(1)).cancelledAt(END.plusHours(2))
                .updatedAt(END.plusHours(3)).build();
    }

    @Test
    void stayUsesCompletedCancelledOrUpdatedAt() {
        assertEquals(END.plusHours(1), ChatClosure.endedAt(stay(StayStatus.COMPLETED)));
        assertEquals(END.plusHours(2), ChatClosure.endedAt(stay(StayStatus.CANCELLED)));
        assertEquals(END.plusHours(3), ChatClosure.endedAt(stay(StayStatus.NO_SHOW)));
        assertEquals(END.plusHours(3), ChatClosure.endedAt(
                StayBooking.builder().status(StayStatus.COMPLETED).updatedAt(END.plusHours(3)).build()));
    }

    @Test
    void aStayWithMoneyToReturnKeepsItsChatForAWeek() {
        StayBooking b = stay(StayStatus.CANCELLED);
        b.setDownpaymentRefund(330.0);
        assertEquals(END.plusHours(2).plusDays(7), ChatClosure.endedAt(b));
        b.setDownpaymentRefund(0.0);
        assertEquals(END.plusHours(2), ChatClosure.endedAt(b));
        b.setDownpaymentRefund(null);
        b.setPaymentReference("9012345"); // sent, but the host said it never arrived
        assertEquals(END.plusHours(2).plusDays(7), ChatClosure.endedAt(b));
    }

    @Test
    void liveStaysNeverEnded() {
        for (StayStatus s : new StayStatus[]{StayStatus.PENDING, StayStatus.AWAITING_PAYMENT, StayStatus.CONFIRMED, StayStatus.CHECKED_IN}) {
            assertNull(ChatClosure.endedAt(stay(s)), s.name());
        }
    }

    private static MerchantOrder order(MerchantOrderStatus s) {
        return MerchantOrder.builder().status(s).deliveredAt(END).statusChangedAt(END.plusHours(1))
                .updatedAt(END.plusHours(2)).build();
    }

    @Test
    void deliveryUsesDeliveredAtElseStatusChangedAt() {
        assertEquals(END, ChatClosure.endedAt(order(MerchantOrderStatus.DELIVERED)));
        for (MerchantOrderStatus s : new MerchantOrderStatus[]{MerchantOrderStatus.CANCELLED,
                MerchantOrderStatus.REJECTED_BY_MERCHANT, MerchantOrderStatus.EXPIRED}) {
            assertEquals(END.plusHours(1), ChatClosure.endedAt(order(s)), s.name());
        }
        assertEquals(END.plusHours(1), ChatClosure.endedAt(
                MerchantOrder.builder().status(MerchantOrderStatus.DELIVERED).statusChangedAt(END.plusHours(1)).build()));
    }

    @Test
    void activeDeliveryNeverEnded() {
        assertNull(ChatClosure.endedAt(order(MerchantOrderStatus.PENDING_MERCHANT)));
    }
}
