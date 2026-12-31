package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.StayBookingRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StayLifecycleServiceTest {
    private final StayBookingRepository bookingRepo = mock(StayBookingRepository.class);
    private final UserRepository userRepo = mock(UserRepository.class);
    private final GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
    private final ChatNotificationService chat = mock(ChatNotificationService.class);
    private final jakarta.persistence.EntityManager em = mock(jakarta.persistence.EntityManager.class);
    private final com.wegotcha.backend.repository.ReportRepository reports = mock(com.wegotcha.backend.repository.ReportRepository.class);
    private final StayAutoCompleteStep step = new StayAutoCompleteStep(bookingRepo, userRepo, ledger, chat, em, reports);
    private final StayLifecycleService service = new StayLifecycleService(bookingRepo, chat, step, reports, com.wegotcha.backend.support.TestStaff.none());

    private static final LocalDate TODAY = ManilaTime.today();
    private final User owner = User.builder().id(7L).firstName("Olive").build();
    private final User guest = User.builder().id(8L).firstName("Gina").build();
    private final User stranger = User.builder().id(9L).build();
    private Property property;
    private StayBooking booking;

    @BeforeEach
    void setUp() {
        property = Property.builder().id(3L).owner(owner).name("Villa").completionGigCoinsDeduction(10)
                .ownerCancellationCount(0).build();
        booking = StayBooking.builder().id(12L).guest(guest).property(property).status(StayStatus.CONFIRMED).totalPrice(100.0)
                .checkIn(TODAY.plusDays(2)).checkOut(TODAY.plusDays(5)).build();
        when(bookingRepo.findByIdForUpdate(12L)).thenReturn(Optional.of(booking));
        when(userRepo.findByIdForUpdate(7L)).thenReturn(Optional.of(owner));
        when(bookingRepo.save(any(StayBooking.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static void assertStatus(HttpStatus expected, Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        assertEquals(expected, ex.getStatusCode());
    }

    @Test
    void guestCancelsBeforeCheckInAndFreesTheRooms() {
        service.cancel(guest, 12L, null);

        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertNotNull(booking.getCancelledAt());
        assertSame(guest, booking.getCancelledBy());
        verify(chat).postStayNotice(eq(booking), contains("cancelled"), eq(owner));
        verify(ledger, never()).debitUser(any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void guestCannotCancelOnOrAfterCheckInOrWhenCheckedIn() {
        booking.setCheckIn(TODAY);
        assertStatus(HttpStatus.CONFLICT, () -> service.cancel(guest, 12L, null));

        booking.setCheckIn(TODAY.plusDays(2));
        booking.setStatus(StayStatus.CHECKED_IN);
        assertStatus(HttpStatus.CONFLICT, () -> service.cancel(guest, 12L, null));
    }

    @Test
    void aRequestForTodayCanBeTakenBackUntilTheHostAccepts() {
        booking.setCheckIn(TODAY);
        booking.setStatus(StayStatus.PENDING);
        service.cancel(guest, 12L, null);
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
    }

    @Test
    void theGuestMustBeAtThePropertyToReportAMissingHost() {
        booking.setCheckIn(TODAY);
        property.setCheckInTime(java.time.LocalTime.MIDNIGHT);
        property.setLat(15.2);
        property.setLng(120.5);
        assertStatus(HttpStatus.CONFLICT, () -> service.hostNoShow(guest, 12L, new com.wegotcha.backend.dto.PinDTO(15.21, 120.5, null))); // 1.1 km away
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.hostNoShow(guest, 12L, new com.wegotcha.backend.dto.PinDTO()));
        service.hostNoShow(guest, 12L, new com.wegotcha.backend.dto.PinDTO(15.201, 120.5, null));
        verify(reports).save(argThat(r -> r.getNote().contains("111 m from the pin")));

        booking.setStatus(StayStatus.CONFIRMED);
        service.hostNoShow(guest, 12L, null); // an app from before this sends nothing: the admin is told
        verify(reports).save(argThat(r -> r.getNote().contains("sent no location")));
    }

    @Test
    void ownerCancelNeedsAReasonAndCountsAgainstTheProperty() {
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.cancel(owner, 12L, " "));
        verify(bookingRepo, never()).save(any());

        service.cancel(owner, 12L, "Flooding");
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertEquals("Flooding", booking.getCancelReason());
        assertEquals(1, property.getOwnerCancellationCount());
        verify(chat).postStayNotice(eq(booking), contains("Flooding"), eq(guest));
    }

    @Test
    void thirdUserCannotAct() {
        assertStatus(HttpStatus.FORBIDDEN, () -> service.cancel(stranger, 12L, "x"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.checkIn(stranger, 12L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.complete(stranger, 12L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.noShow(stranger, 12L));
    }

    @Test
    void checkInNeedsTheCheckInDate() {
        assertStatus(HttpStatus.CONFLICT, () -> service.checkIn(owner, 12L));

        booking.setCheckIn(TODAY);
        service.checkIn(owner, 12L);
        assertEquals(StayStatus.CHECKED_IN, booking.getStatus());
    }

    @Test
    void completeNeedsTheCheckOutDateAndChargesTheFee() {
        booking.setStatus(StayStatus.CHECKED_IN);
        booking.setCheckIn(TODAY.minusDays(3));
        booking.setCheckOut(TODAY.plusDays(1));
        balance(50);
        assertStatus(HttpStatus.CONFLICT, () -> service.complete(owner, 12L));
        verify(ledger, never()).debitUser(any(), anyInt(), any(), any(), any(), any());

        booking.setCheckOut(TODAY);
        service.complete(owner, 12L);
        assertEquals(StayStatus.COMPLETED, booking.getStatus());
        assertNotNull(booking.getCompletedAt());
        verify(ledger).debitUser(eq(owner), eq(10), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
    }

    private void checkedInAndDue() {
        booking.setStatus(StayStatus.CHECKED_IN);
        booking.setCheckIn(TODAY.minusDays(3));
        booking.setCheckOut(TODAY);
    }

    private void balance(Integer coins) {
        owner.setGigCoins(coins);
    }

    @Test
    void doubleCompletionChargesOnce() {
        checkedInAndDue();
        balance(100);

        service.complete(owner, 12L);
        service.complete(owner, 12L); // second press sees COMPLETED on the locked row
        assertFalse(step.autoComplete(12L, 3));

        verify(ledger, times(1)).debitUser(any(), anyInt(), any(), any(), any(), any());
        assertEquals(StayStatus.COMPLETED, booking.getStatus());
    }

    @Test
    void feeIsPercentOfTheFinalTotalRoundedUp() {
        checkedInAndDue();
        balance(500);
        booking.setTotalPrice(900.0); // total after an accepted counter
        service.complete(owner, 12L);
        verify(ledger).debitUser(eq(owner), eq(90), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));

        booking.setStatus(StayStatus.CHECKED_IN);
        booking.setTotalPrice(905.0);
        property.setCompletionFeePercent(15); // 135.75 -> 136
        service.complete(owner, 12L);
        verify(ledger).debitUser(eq(owner), eq(136), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
    }

    @Test
    void enoughBalanceIsDebitedTheFeeOnce() {
        checkedInAndDue();
        balance(10);
        service.complete(owner, 12L);
        verify(ledger, times(1)).debitUser(eq(owner), eq(10), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
    }

    @Test
    void shortBalanceDebitsOnlyTheBalanceAndNeverThrowsInsideTheTransaction() {
        checkedInAndDue();
        balance(3);

        service.complete(owner, 12L);

        assertEquals(StayStatus.COMPLETED, booking.getStatus());
        verify(ledger, times(1)).debitUser(eq(owner), eq(3), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
        verify(ledger, never()).debitUser(any(), eq(10), any(), any(), any(), any());
    }

    @Test
    void emptyOrNullBalanceChargesNothingButStillCompletes() {
        checkedInAndDue();
        balance(0);
        service.complete(owner, 12L);
        assertEquals(StayStatus.COMPLETED, booking.getStatus());

        booking.setStatus(StayStatus.CHECKED_IN);
        balance(null);
        service.complete(owner, 12L);
        assertEquals(StayStatus.COMPLETED, booking.getStatus());
        verify(ledger, never()).debitUser(any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void zeroFeeMakesNoLedgerCall() {
        checkedInAndDue();
        property.setCompletionFeePercent(0);
        balance(50);
        service.complete(owner, 12L);
        assertEquals(StayStatus.COMPLETED, booking.getStatus());
        verifyNoInteractions(ledger);
    }

    @Test
    void feeIsChargedAgainstTheBalanceRefreshedUnderLock() {
        checkedInAndDue();
        balance(50); // stale managed value
        doAnswer(i -> { owner.setGigCoins(3); return null; }).when(em)
                .refresh(owner, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        service.complete(owner, 12L);
        verify(ledger).debitUser(eq(owner), eq(3), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
    }

    @Test
    void completeLocksFirstAndNeverUsesPlainFindById() {
        checkedInAndDue();
        balance(50);
        service.complete(owner, 12L);

        InOrder order = inOrder(bookingRepo, userRepo, ledger);
        order.verify(bookingRepo).findByIdForUpdate(12L);
        order.verify(bookingRepo).save(booking);
        order.verify(userRepo).findByIdForUpdate(7L);
        order.verify(ledger).debitUser(any(), anyInt(), any(), any(), any(), any());
        verify(bookingRepo, never()).findById(any());
    }

    @Test
    void stepLocksFirstThenCompletesAndNotifies() {
        booking.setStatus(StayStatus.CHECKED_IN);
        booking.setCheckOut(TODAY.minusDays(4));
        balance(50);

        assertTrue(step.autoComplete(12L, 3));

        assertEquals(StayStatus.COMPLETED, booking.getStatus());
        InOrder order = inOrder(bookingRepo, ledger, chat);
        order.verify(bookingRepo).findByIdForUpdate(12L);
        order.verify(bookingRepo).save(booking);
        order.verify(ledger).debitUser(eq(owner), eq(10), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
        order.verify(chat).postStayNotice(eq(booking), contains("automatically"), isNull());
        verify(bookingRepo, never()).findById(any());
    }

    @Test
    void stepSkipsAStayWhoseLockedStatusIsNoLongerOpen() {
        for (StayStatus closed : List.of(StayStatus.COMPLETED, StayStatus.CANCELLED, StayStatus.NO_SHOW)) {
            booking.setStatus(closed);
            assertFalse(step.autoComplete(12L, 3));
            assertEquals(closed, booking.getStatus());
        }
        verify(ledger, never()).debitUser(any(), anyInt(), any(), any(), any(), any());
        verifyNoInteractions(chat);
        verify(bookingRepo, never()).save(any());
    }

    @Test
    void schedulerRunsOneStepPerIdAndNeverLoadsEntities() {
        StayAutoCompleteStep mockStep = mock(StayAutoCompleteStep.class);
        StayLifecycleService scheduler = new StayLifecycleService(bookingRepo, chat, mockStep, reports, com.wegotcha.backend.support.TestStaff.none());
        when(bookingRepo.findDueForAutoCompleteIds(TODAY.minusDays(3))).thenReturn(List.of(1L, 2L, 3L));
        when(mockStep.autoComplete(anyLong(), anyInt())).thenReturn(true);
        when(mockStep.autoComplete(eq(2L), anyInt())).thenReturn(false); // already closed under the lock

        assertEquals(2, scheduler.autoCompleteDue());

        verify(mockStep).autoComplete(1L, 3);
        verify(mockStep).autoComplete(2L, 3);
        verify(mockStep).autoComplete(3L, 3);
        verify(bookingRepo, never()).findById(any());
        verify(bookingRepo, never()).findByIdForUpdate(any());
    }

    @Test
    void oneFailingStayDoesNotStopTheBatch() {
        StayAutoCompleteStep mockStep = mock(StayAutoCompleteStep.class);
        StayLifecycleService scheduler = new StayLifecycleService(bookingRepo, chat, mockStep, reports, com.wegotcha.backend.support.TestStaff.none());
        when(bookingRepo.findDueForAutoCompleteIds(TODAY.minusDays(3))).thenReturn(List.of(1L, 2L, 3L));
        when(mockStep.autoComplete(anyLong(), anyInt())).thenReturn(true);
        when(mockStep.autoComplete(eq(2L), anyInt())).thenThrow(new IllegalStateException("chat down"));

        assertEquals(2, scheduler.autoCompleteDue());

        verify(mockStep).autoComplete(3L, 3);
    }

    @Test
    void cancelLocksFirstAndNeverUsesPlainFindById() {
        service.cancel(guest, 12L, null);
        InOrder order = inOrder(bookingRepo);
        order.verify(bookingRepo).findByIdForUpdate(12L);
        order.verify(bookingRepo).save(booking);
        verify(bookingRepo, never()).findById(any());
    }

    @Test
    void ownerCancelCountsOnce() {
        service.cancel(owner, 12L, "Flooding");
        assertEquals(1, property.getOwnerCancellationCount());
        assertStatus(HttpStatus.CONFLICT, () -> service.cancel(owner, 12L, "Again")); // now CANCELLED on the locked row
        assertEquals(1, property.getOwnerCancellationCount());
    }

    @Test
    void zeroFeeAndNoShowChargeNothing() {
        property.setCompletionFeePercent(0);
        booking.setCheckIn(TODAY.minusDays(1));
        service.noShow(owner, 12L);

        assertEquals(StayStatus.NO_SHOW, booking.getStatus());
        verify(ledger, never()).debitUser(any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void autoCompleteCompletesDueStaysAndChargesOnce() {
        booking.setStatus(StayStatus.CHECKED_IN);
        booking.setCheckOut(TODAY.minusDays(4));
        balance(50);
        when(bookingRepo.findDueForAutoCompleteIds(TODAY.minusDays(3))).thenReturn(List.of(12L));

        assertEquals(1, service.autoCompleteDue());

        assertEquals(StayStatus.COMPLETED, booking.getStatus());
        verify(ledger).debitUser(eq(owner), eq(10), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
        verify(chat).postStayNotice(eq(booking), contains("automatically"), isNull());
    }

    @Test
    void adminCancellationOnlyTouchesUpcomingConfirmedStays() {
        StayBooking first = StayBooking.builder().id(20L).guest(guest).property(property)
                .status(StayStatus.CONFIRMED).checkIn(TODAY.plusDays(1)).build();
        when(bookingRepo.findFutureConfirmedByPropertyId(3L, TODAY)).thenReturn(List.of(first));

        assertEquals(1, service.cancelFutureForProperty(property, "Property was deactivated by an admin"));

        assertEquals(StayStatus.CANCELLED, first.getStatus());
        assertNull(first.getCancelledBy());
        assertNotNull(first.getCancelledAt());
        verify(chat).postStayNotice(eq(first), contains("admin"), eq(guest));
    }

    @Test
    void ownerConfirmsPending() {
        booking.setStatus(StayStatus.PENDING);

        service.confirm(owner, 12L);

        assertEquals(StayStatus.CONFIRMED, booking.getStatus());
        verify(chat).postStayNotice(eq(booking), contains("check-in code"), eq(guest));
    }

    @Test
    void confirmRejectsNonOwnerWith403() {
        booking.setStatus(StayStatus.PENDING);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.confirm(guest, 12L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.confirm(stranger, 12L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.decline(guest, 12L, "x"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.decline(stranger, 12L, "x"));
        assertEquals(StayStatus.PENDING, booking.getStatus());
    }

    @Test
    void confirmRejectsNonPendingWith409() {
        booking.setStatus(StayStatus.CANCELLED);
        assertStatus(HttpStatus.CONFLICT, () -> service.confirm(owner, 12L));
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
    }

    @Test
    void ownerDeclinesPendingWithReasonAndNoPenalty() {
        booking.setStatus(StayStatus.PENDING);

        service.decline(owner, 12L, "Fully booked");

        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertEquals("Fully booked", booking.getCancelReason());
        assertSame(owner, booking.getCancelledBy());
        assertNotNull(booking.getCancelledAt());
        assertEquals(0, property.getOwnerCancellationCount());
        verify(chat).postStayNotice(eq(booking), contains("declined"), eq(guest));
    }

    @Test
    void declineRequiresReasonWith400() {
        booking.setStatus(StayStatus.PENDING);
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.decline(owner, 12L, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.decline(owner, 12L, "  "));
        assertEquals(StayStatus.PENDING, booking.getStatus());
        verify(bookingRepo, never()).save(any());
    }

    @Test
    void declineRejectsNonPendingWith409() {
        assertStatus(HttpStatus.CONFLICT, () -> service.decline(owner, 12L, "No"));
        assertEquals(StayStatus.CONFIRMED, booking.getStatus());
        assertEquals(0, property.getOwnerCancellationCount());
    }

    @Test
    void guestWithdrawsPendingRequest() {
        booking.setStatus(StayStatus.PENDING);

        service.cancel(guest, 12L, null);

        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertSame(guest, booking.getCancelledBy());
        verify(chat).postStayNotice(eq(booking), contains("cancelled"), eq(owner));
    }

    @Test
    void guestWithdrawsPendingOnTheDayBeforeCheckIn() {
        booking.setStatus(StayStatus.PENDING);
        booking.setCheckIn(TODAY.plusDays(1));
        service.cancel(guest, 12L, null);
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
    }

    @Test
    void ownerCancelOfPendingViaCancelIsRejected() {
        booking.setStatus(StayStatus.PENDING);
        assertStatus(HttpStatus.CONFLICT, () -> service.cancel(owner, 12L, "x"));
        assertEquals(StayStatus.PENDING, booking.getStatus());
        assertEquals(0, property.getOwnerCancellationCount());
    }

    @Test
    void expiresStalePendingAndNotifiesGuest() {
        booking.setStatus(StayStatus.PENDING);
        when(bookingRepo.findExpiredPendingIds(any(), any(), any())).thenReturn(List.of(12L));

        assertEquals(1, service.expirePendingDue());

        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertNull(booking.getCancelledBy());
        assertEquals("Host did not respond in time", booking.getCancelReason());
        assertNotNull(booking.getCancelledAt());
        verify(chat).postStayNotice(eq(booking), contains("expired"), eq(guest));
    }

    @Test
    void expirySkipsBookingNoLongerPending() {
        booking.setStatus(StayStatus.CONFIRMED);

        assertFalse(step.expirePending(12L));

        assertEquals(StayStatus.CONFIRMED, booking.getStatus());
        verifyNoInteractions(chat);
        verify(bookingRepo, never()).save(any());
    }

    @Test
    void oneFailingExpiryDoesNotStopTheBatch() {
        StayAutoCompleteStep mockStep = mock(StayAutoCompleteStep.class);
        StayLifecycleService scheduler = new StayLifecycleService(bookingRepo, chat, mockStep, reports, com.wegotcha.backend.support.TestStaff.none());
        when(bookingRepo.findExpiredPendingIds(any(), any(), any())).thenReturn(List.of(12L, 13L));
        when(mockStep.expirePending(12L)).thenThrow(new IllegalStateException("chat down"));
        when(mockStep.expirePending(13L)).thenReturn(true);

        assertEquals(1, scheduler.expirePendingDue());

        verify(mockStep).expirePending(13L);
    }

    @Test
    void cancelledByIsDerivedFromTheStoredCanceller() {
        User guest = booking.getGuest();
        assertNull(com.wegotcha.backend.mapper.StayMapper.cancelledBy(booking));
        booking.setStatus(StayStatus.CANCELLED);
        assertEquals("ADMIN", com.wegotcha.backend.mapper.StayMapper.cancelledBy(booking));
        booking.setCancelledBy(guest);
        assertEquals("GUEST", com.wegotcha.backend.mapper.StayMapper.cancelledBy(booking));
        booking.setCancelledBy(owner);
        assertEquals("OWNER", com.wegotcha.backend.mapper.StayMapper.cancelledBy(booking));
    }

    // ---- counter offers ----

    private void pending() {
        booking.setStatus(StayStatus.PENDING);
        booking.setTotalPrice(1000.0);
        booking.setOriginalTotal(1000.0);
        booking.setNegotiable(true);
    }

    @Test
    void counterOnFixedPriceBookingIsRejected() {
        pending();
        booking.setNegotiable(false);
        assertStatus(HttpStatus.CONFLICT, () -> service.counter(owner, 12L, 900.0, null, null));
    }

    @Test
    void ownerCountersGuestAcceptsAndStayConfirmsAtTheCounterTotal() {
        pending();
        service.counter(owner, 12L, 900.0, "Weekday rate", null);
        assertEquals(StayStatus.PENDING, booking.getStatus());
        assertEquals(900.0, booking.getCounterTotal());
        assertEquals(StayCounterParty.OWNER, booking.getCounterParty());
        assertEquals(1, booking.getCounterRound());
        assertEquals(1000.0, booking.getOriginalTotal());
        verify(chat).postStayNotice(eq(booking), contains("900"), eq(guest));

        service.acceptCounter(guest, 12L, 1);

        assertEquals(StayStatus.CONFIRMED, booking.getStatus());
        assertEquals(900.0, booking.getTotalPrice());
        assertNull(booking.getCounterTotal());
        assertNull(booking.getCounterParty());
        assertEquals(1000.0, booking.getOriginalTotal());
    }

    @Test
    void guestCountersBackAndOwnerConfirmAcceptsIt() {
        pending();
        service.counter(owner, 12L, 900.0, null, null);
        service.counter(guest, 12L, 950.0, null, 1);
        assertEquals(StayCounterParty.GUEST, booking.getCounterParty());
        assertEquals(2, booking.getCounterRound());

        service.confirm(owner, 12L);

        assertEquals(StayStatus.CONFIRMED, booking.getStatus());
        assertEquals(950.0, booking.getTotalPrice());
        assertNull(booking.getCounterParty());
    }

    @Test
    void ownerCannotConfirmOrCounterWhileTheirOwnCounterIsPending() {
        pending();
        service.counter(owner, 12L, 900.0, null, null);
        assertStatus(HttpStatus.CONFLICT, () -> service.confirm(owner, 12L));
        assertStatus(HttpStatus.CONFLICT, () -> service.counter(owner, 12L, 800.0, null, null));
        assertStatus(HttpStatus.CONFLICT, () -> service.acceptCounter(owner, 12L, null));
    }

    @Test
    void guestCannotCounterOrAcceptWithoutAnOwnerCounter() {
        pending();
        assertStatus(HttpStatus.CONFLICT, () -> service.counter(guest, 12L, 900.0, null, null));
        assertStatus(HttpStatus.CONFLICT, () -> service.acceptCounter(guest, 12L, null));
    }

    @Test
    void nonParticipantIsForbidden() {
        pending();
        assertStatus(HttpStatus.FORBIDDEN, () -> service.counter(stranger, 12L, 900.0, null, null));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.acceptCounter(stranger, 12L, null));
    }

    @Test
    void staleCounterRoundIsRejected() {
        pending();
        service.counter(owner, 12L, 900.0, null, null);
        assertStatus(HttpStatus.CONFLICT, () -> service.acceptCounter(guest, 12L, 0));
        assertStatus(HttpStatus.CONFLICT, () -> service.counter(guest, 12L, 950.0, null, 0));
        assertEquals(StayStatus.PENDING, booking.getStatus());
    }

    @Test
    void counterStopsAtTheRoundCap() {
        pending();
        booking.setCounterRound(com.wegotcha.backend.mapper.ApplicationMapper.MAX_OFFER_ROUNDS);
        booking.setCounterParty(StayCounterParty.GUEST);
        booking.setCounterTotal(800.0);
        assertStatus(HttpStatus.CONFLICT, () -> service.counter(owner, 12L, 900.0, null, null));
    }

    @Test
    void counterOnNonPendingStayIsRejected() {
        for (StayStatus s : List.of(StayStatus.CONFIRMED, StayStatus.CANCELLED, StayStatus.CHECKED_IN)) {
            booking.setStatus(s);
            assertStatus(HttpStatus.CONFLICT, () -> service.counter(owner, 12L, 900.0, null, null));
        }
    }

    @Test
    void counterAtThePriceOnTheTableOrOutOfRangeIsABadRequest() {
        pending();
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.counter(owner, 12L, 1000.0, null, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.counter(owner, 12L, 0.0, null, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.counter(owner, 12L, 2_000_000.0, null, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.counter(owner, 12L, null, null, null));
        service.counter(owner, 12L, 900.0, null, null);
        // guest countering back at the owner's own price is the same as accepting
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.counter(guest, 12L, 900.0, null, 1));
    }

    @Test
    void declineAndGuestCancelClearTheCounter() {
        pending();
        service.counter(owner, 12L, 900.0, null, null);
        service.decline(owner, 12L, "Full");
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertNull(booking.getCounterTotal());
        assertNull(booking.getCounterParty());

        pending();
        booking.setCancelledAt(null);
        service.counter(owner, 12L, 900.0, null, null);
        service.cancel(guest, 12L, null);
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertNull(booking.getCounterParty());
    }

    @Test
    void aCounteredPendingStayStillExpiresAndClearsTheCounter() {
        pending();
        service.counter(owner, 12L, 900.0, null, null);

        assertTrue(step.expirePending(12L));

        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertNull(booking.getCounterTotal());
        assertNull(booking.getCounterParty());
    }

    @Test
    void acceptingACounterRecomputesTheSavedServiceFee() {
        pending();
        booking.setServiceFeePercent(10);
        booking.setServiceFee(100.0);
        service.counter(owner, 12L, 900.0, null, null);
        service.acceptCounter(guest, 12L, 1);
        assertEquals(10, booking.getServiceFeePercent());
        assertEquals(90.0, booking.getServiceFee());
    }

    @Test
    void completionChargesTheSavedServiceFee() {
        booking.setStatus(StayStatus.CHECKED_IN);
        booking.setCheckOut(TODAY.minusDays(4));
        booking.setServiceFeePercent(10);
        booking.setServiceFee(15.0);
        balance(50);
        assertTrue(step.autoComplete(12L, 3));
        verify(ledger).debitUser(eq(owner), eq(15), eq(TransactionType.COMPLETION_DEDUCTION_STAY), anyString(), isNull(), eq("system"));
    }

    @Test
    void counterNeverTouchesTheRoomListingPrice() {
        pending();
        RoomType room = RoomType.builder().id(1L).pricePerNight(500.0).build();
        booking.setRoomType(room);
        service.counter(owner, 12L, 900.0, null, null);
        service.acceptCounter(guest, 12L, null);
        assertEquals(500.0, room.getPricePerNight());
    }

    @Test
    void aStayNobodyCheckedInToClosesWithoutAFee() {
        booking.setCheckOut(TODAY.minusDays(4));
        balance(50);
        assertTrue(step.autoComplete(12L, 3));
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        verify(ledger, never()).debitUser(any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void theGuestReportsAMissingHostOnceTheDateArrives() {
        assertStatus(HttpStatus.CONFLICT, () -> service.hostNoShow(guest, 12L, null)); // two days early
        booking.setCheckIn(TODAY);
        property.setCheckInTime(java.time.LocalTime.of(23, 59));
        assertStatus(HttpStatus.CONFLICT, () -> service.hostNoShow(guest, 12L, null)); // the host only has to be there from the check-in time
        property.setCheckInTime(java.time.LocalTime.MIDNIGHT);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.hostNoShow(owner, 12L, null));
        service.hostNoShow(guest, 12L, null);
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        verify(reports).save(argThat(r -> r.getTargetUser() == owner && r.getReporter() == guest && r.getTargetId() == 3L));
        assertStatus(HttpStatus.CONFLICT, () -> service.noShow(owner, 12L)); // the host cannot answer with a no-show

        booking.setStatus(StayStatus.CHECKED_IN);
        assertStatus(HttpStatus.CONFLICT, () -> service.hostNoShow(guest, 12L, null));
    }

    // ---- downpayment ----

    private static final String PROOF = "https://res.cloudinary.com/c/proof.jpg";

    private String proof() {
        String cloud = com.wegotcha.backend.common.UploadUrl.configuredCloudName();
        return cloud == null || cloud.isBlank() ? PROOF : "https://res.cloudinary.com/" + cloud + "/proof.jpg";
    }

    /** A 1,000 stay with a 100 fee and a 30% downpayment, accepted and waiting for the guest's money. */
    private void awaiting() {
        booking.setStatus(StayStatus.PENDING);
        booking.setTotalPrice(1000.0);
        booking.setServiceFeePercent(10);
        booking.setServiceFee(100.0);
        booking.setDownpaymentPercent(30);
        booking.setCheckIn(TODAY.plusDays(10));
        booking.setCheckOut(TODAY.plusDays(12));
        service.confirm(owner, 12L);
    }

    private void paid() {
        awaiting();
        service.submitDownpayment(guest, 12L, " 9012345 ", proof());
    }

    private void secured() {
        paid();
        service.downpaymentReceived(owner, 12L);
    }

    @Test
    void acceptingAStayWithADownpaymentWaitsForTheMoney() {
        awaiting();
        assertEquals(StayStatus.AWAITING_PAYMENT, booking.getStatus());
        assertEquals(330.0, booking.getDownpaymentAmount());
        assertTrue(booking.getPaymentDeadline().isAfter(ManilaTime.now().plusHours(23)));
        verify(chat).postStayNotice(eq(booking), contains("330"), eq(guest));
    }

    @Test
    void theDeadlineNeverPassesTheCheckInDay() {
        booking.setStatus(StayStatus.PENDING);
        booking.setDownpaymentPercent(20);
        booking.setCheckIn(TODAY);
        service.confirm(owner, 12L);
        assertEquals(TODAY, booking.getPaymentDeadline().toLocalDate());
    }

    @Test
    void anAgreedCounterPriceSetsTheDownpaymentToo() {
        booking.setStatus(StayStatus.PENDING);
        booking.setNegotiable(true);
        booking.setServiceFeePercent(10);
        booking.setDownpaymentPercent(50);
        service.counter(owner, 12L, 2000.0, null, null);
        service.acceptCounter(guest, 12L, null);
        assertEquals(StayStatus.AWAITING_PAYMENT, booking.getStatus());
        assertEquals(1100.0, booking.getDownpaymentAmount());
    }

    @Test
    void guestPaysAndTheHostConfirms() {
        awaiting();
        assertStatus(HttpStatus.FORBIDDEN, () -> service.submitDownpayment(owner, 12L, "1", proof()));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.submitDownpayment(guest, 12L, " ", proof()));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.submitDownpayment(guest, 12L, "1", "https://evil.test/a.jpg"));
        assertStatus(HttpStatus.CONFLICT, () -> service.downpaymentReceived(owner, 12L));

        service.submitDownpayment(guest, 12L, " 9012345 ", proof());
        assertEquals("9012345", booking.getPaymentReference());
        assertNotNull(booking.getPaymentSubmittedAt());
        service.submitDownpayment(guest, 12L, "9012346", proof()); // a typo can be fixed while the host has not answered
        assertEquals("9012346", booking.getPaymentReference());

        assertStatus(HttpStatus.FORBIDDEN, () -> service.downpaymentReceived(guest, 12L));
        service.downpaymentReceived(owner, 12L);
        assertEquals(StayStatus.CONFIRMED, booking.getStatus());
        assertNotNull(booking.getPaymentConfirmedAt());
        assertStatus(HttpStatus.CONFLICT, () -> service.submitDownpayment(guest, 12L, "1", proof()));
    }

    @Test
    void notReceivedKeepsTheProofAndGivesANewDeadline() {
        paid();
        booking.setPaymentDeadline(ManilaTime.now().minusHours(1));
        int round = booking.getDownpaymentRound();
        service.downpaymentNotReceived(owner, 12L);
        assertEquals(StayStatus.AWAITING_PAYMENT, booking.getStatus());
        assertNull(booking.getPaymentSubmittedAt());
        assertEquals("9012345", booking.getPaymentReference());
        assertEquals(proof(), booking.getPaymentProofUrl());
        assertTrue(booking.getPaymentDeadline().isAfter(ManilaTime.now()));
        assertTrue(booking.getDownpaymentRound() > round); // or the next alert would be dropped as a repeat
        assertStatus(HttpStatus.CONFLICT, () -> service.downpaymentNotReceived(owner, 12L));
    }

    @Test
    void guestGetsItAllBackThreeDaysBeforeButNotTwo() {
        secured();
        booking.setCheckIn(TODAY.plusDays(3));
        service.cancel(guest, 12L, null);
        assertEquals(330.0, booking.getDownpaymentRefund());

        secured();
        booking.setCheckIn(TODAY.plusDays(2));
        service.cancel(guest, 12L, null);
        assertEquals(0.0, booking.getDownpaymentRefund());
    }

    @Test
    void hostOrAdminCancelReturnsItAllAndANoShowReturnsNothing() {
        secured();
        booking.setCheckIn(TODAY.plusDays(1));
        service.cancel(owner, 12L, "Broken pipe");
        assertEquals(330.0, booking.getDownpaymentRefund());

        secured();
        when(bookingRepo.findFutureConfirmedByPropertyId(eq(3L), any())).thenReturn(List.of(booking));
        service.cancelFutureForProperty(property, "closed");
        assertEquals(330.0, booking.getDownpaymentRefund());

        secured();
        booking.setCheckIn(TODAY.minusDays(1));
        service.noShow(owner, 12L);
        assertEquals(0.0, booking.getDownpaymentRefund());

        secured();
        step.autoComplete(12L, 3);
        assertEquals(StayStatus.CANCELLED, booking.getStatus());
        assertEquals(0.0, booking.getDownpaymentRefund());
    }

    @Test
    void cancellingBeforeTheHostConfirmedReturnsWhatWasSent() {
        paid();
        booking.setCheckIn(TODAY.plusDays(1));
        service.cancel(guest, 12L, null);
        assertEquals(330.0, booking.getDownpaymentRefund());

        booking.setPaymentSubmittedAt(null);
        booking.setPaymentConfirmedAt(null);
        booking.setDownpaymentRefund(null);
        awaiting();
        service.cancel(owner, 12L, "Sorry");
        assertNull(booking.getDownpaymentRefund()); // nothing was sent, so nothing is due
    }

    @Test
    void anUnpaidStayIsReleasedAtTheDeadlineButASentPaymentIsNot() {
        awaiting();
        assertFalse(step.closeUnpaid(12L));
        booking.setPaymentDeadline(ManilaTime.now().minusMinutes(1));
        assertTrue(step.closeUnpaid(12L));
        assertEquals(StayStatus.CANCELLED, booking.getStatus());

        paid();
        booking.setPaymentDeadline(ManilaTime.now().minusMinutes(1));
        assertFalse(step.closeUnpaid(12L));
        assertEquals(StayStatus.AWAITING_PAYMENT, booking.getStatus());
    }

    @Test
    void aPaymentTheHostDeniesGoesToAdminHoweverTheStayEnds() {
        denied();
        booking.setPaymentDeadline(ManilaTime.now().minusMinutes(1));
        assertTrue(step.closeUnpaid(12L));
        denied();
        service.cancel(guest, 12L, "changed plans");
        denied();
        service.cancel(owner, 12L, "full");
        org.mockito.ArgumentCaptor<Report> sent = org.mockito.ArgumentCaptor.forClass(Report.class);
        verify(reports, times(3)).save(sent.capture());
        assertTrue(sent.getValue().getNote().contains("9012345"), sent.getValue().getNote());
        assertEquals(guest, sent.getValue().getReporter());
        assertNull(booking.getDownpaymentRefund()); // nobody knows yet who is right
        assertNotNull(booking.getPaymentProofUrl());
    }

    /** The guest sent proof and the host answered that it never arrived. */
    private void denied() {
        paid();
        service.downpaymentNotReceived(owner, 12L);
    }

    @Test
    void aGuestMarkedNoShowCanSayTheyWereThereOnce() {
        assertStatus(HttpStatus.CONFLICT, () -> service.disputeNoShow(guest, 12L));
        booking.setStatus(StayStatus.NO_SHOW);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.disputeNoShow(owner, 12L));
        service.disputeNoShow(guest, 12L);
        service.disputeNoShow(guest, 12L);
        verify(reports, times(1)).save(argThat(r -> r.getTargetUser() == owner && r.getReporter() == guest));
        assertEquals(StayStatus.NO_SHOW, booking.getStatus()); // the admin decides
    }

    @Test
    void aRequestForTodayGetsTwoHoursButNotBeforeTenInTheMorning() {
        assertEquals(java.time.LocalDateTime.of(2027, 1, 10, 13, 0), StayLifecycleService.sameDayCutoff(java.time.LocalDateTime.of(2027, 1, 10, 15, 0)));
        assertEquals(java.time.LocalDateTime.of(2027, 1, 9, 9, 30), StayLifecycleService.sameDayCutoff(java.time.LocalDateTime.of(2027, 1, 10, 9, 30)));
    }

    @Test
    void aSilentHostCannotKeepTheMoney() {
        property.setCheckInTime(java.time.LocalTime.MIDNIGHT);
        paid();
        assertStatus(HttpStatus.CONFLICT, () -> service.hostNoShow(guest, 12L, null));
        booking.setCheckIn(TODAY);
        assertFalse(step.closeUnpaid(12L));
        service.hostNoShow(guest, 12L, null);
        assertEquals(330.0, booking.getDownpaymentRefund());
        verify(reports).save(any(Report.class));

        paid();
        booking.setCheckIn(TODAY.minusDays(1));
        assertTrue(step.closeUnpaid(12L));
        assertEquals(330.0, booking.getDownpaymentRefund());
        verify(reports, times(2)).save(any(Report.class));

        awaiting(); // nothing sent: no missing-host report
        booking.setPaymentSubmittedAt(null);
        booking.setCheckIn(TODAY);
        assertStatus(HttpStatus.CONFLICT, () -> service.hostNoShow(guest, 12L, null));
    }

    @Test
    void noShowOpensSixHoursAfterTheCheckInTime() {
        property.setCheckInTime(java.time.LocalTime.of(20, 30));
        booking.setCheckIn(LocalDate.of(2027, 1, 10));
        assertEquals(java.time.LocalDateTime.of(2027, 1, 11, 2, 30), StayLifecycleService.noShowFrom(booking));
        property.setCheckInTime(null); // no time set: 2 PM
        assertEquals(java.time.LocalDateTime.of(2027, 1, 10, 20, 0), StayLifecycleService.noShowFrom(booking));

        property.setCheckInTime(java.time.LocalTime.of(23, 59));
        booking.setCheckIn(TODAY);
        assertStatus(HttpStatus.CONFLICT, () -> service.noShow(owner, 12L));
        assertEquals(StayStatus.CONFIRMED, booking.getStatus());
    }
}
