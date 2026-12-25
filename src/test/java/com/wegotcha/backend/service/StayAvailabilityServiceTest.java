package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.RoomBlock;
import com.wegotcha.backend.domain.RoomType;
import com.wegotcha.backend.domain.StayBooking;
import com.wegotcha.backend.repository.RoomBlockRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StayAvailabilityServiceTest {

    @Mock StayBookingRepository bookingRepo;
    @Mock RoomBlockRepository blockRepo;
    @InjectMocks StayAvailabilityService svc;

    static LocalDate d(int day) { return LocalDate.of(2027, 3, day); }

    RoomType room() { return RoomType.builder().id(1L).unitCount(3).build(); }

    StayBooking booking(int qty, int in, int out) {
        return StayBooking.builder().quantity(qty).checkIn(d(in)).checkOut(d(out)).build();
    }

    RoomBlock block(int units, int start, int end) {
        return RoomBlock.builder().units(units).startDate(d(start)).endDate(d(end)).build();
    }

    // Mocks return the given rows for any window; the service must itself ignore nights outside each row.
    void given(List<StayBooking> bookings, List<RoomBlock> blocks) {
        when(bookingRepo.findHolding(any(), any(), any())).thenReturn(bookings);
        when(blockRepo.findOverlapping(any(), any(), any())).thenReturn(blocks);
    }

    @Test
    void bookingReducesOnlyItsNights() {
        given(List.of(booking(2, 10, 12)), List.of());
        assertEquals(1, svc.freeUnits(room(), d(10), d(12)));
        assertEquals(3, svc.freeUnits(room(), d(12), d(14)));
    }

    @Test
    void turnoverDayDoesNotOverlap() {
        given(List.of(booking(3, 10, 12)), List.of());
        assertEquals(3, svc.freeUnits(room(), d(12), d(14)));
    }

    @Test
    void blockAndBookingStackOnSharedNight() {
        given(List.of(booking(1, 10, 12)), List.of(block(1, 11, 13)));
        assertEquals(1, svc.freeUnits(room(), d(10), d(13)));
    }

    @Test
    void bookingInMiddleLowersWholeRequest() {
        given(List.of(booking(3, 12, 13)), List.of());
        assertEquals(0, svc.freeUnits(room(), d(10), d(15)));
    }

    @Test
    void pendingRequestHoldsRooms() {
        StayBooking pending = booking(2, 10, 12);
        pending.setStatus(com.wegotcha.backend.domain.StayStatus.PENDING);
        given(List.of(pending), List.of());
        assertEquals(1, svc.freeUnits(room(), d(10), d(12)));
        assertEquals(1, svc.freeUnits(room(), d(10), d(11)));
    }

    @Test
    void bookedNightsAreOnlyTheFullOnes() {
        given(List.of(booking(2, 10, 13)), List.of(block(1, 11, 12)));
        assertEquals(List.of(d(11)), svc.bookedNights(room(), d(9), d(15)));
    }

    @Test
    void theDayAGuestLeavesIsNotABookedNight() {
        given(List.of(booking(3, 10, 12)), List.of());
        assertEquals(List.of(d(10), d(11)), svc.bookedNights(room(), d(9), d(15)));
    }

    @Test
    void maxHeldIsPeakNight() {
        given(List.of(booking(2, 10, 12)), List.of());
        assertEquals(2, svc.maxHeld(room(), d(10), d(14)));
    }
}
