package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.RoomBlock;
import com.wegotcha.backend.domain.RoomType;
import com.wegotcha.backend.domain.StayBooking;
import com.wegotcha.backend.repository.RoomBlockRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
public class StayAvailabilityService {

    private final StayBookingRepository bookingRepo;
    private final RoomBlockRepository blockRepo;

    /** Fewest units free on any night in [checkIn, checkOut), floored at 0. */
    public int freeUnits(RoomType room, LocalDate checkIn, LocalDate checkOut) {
        return Math.max(0, room.getUnitCount() - heldPerNight(room, checkIn, checkOut).max().orElse(0));
    }

    /** Most units held (booked + blocked) on any night in [from, to). */
    public int maxHeld(RoomType room, LocalDate from, LocalDate to) {
        return heldPerNight(room, from, to).max().orElse(0);
    }

    /** Nights in [from, to) with no unit left, for the guest's calendar. */
    public List<LocalDate> bookedNights(RoomType room, LocalDate from, LocalDate to) {
        int[] held = heldPerNight(room, from, to).toArray();
        return IntStream.range(0, held.length).filter(i -> held[i] >= room.getUnitCount())
                .mapToObj(from::plusDays).toList();
    }

    private IntStream heldPerNight(RoomType room, LocalDate from, LocalDate to) {
        List<StayBooking> bookings = bookingRepo.findHolding(room.getId(), from, to);
        List<RoomBlock> blocks = blockRepo.findOverlapping(room.getId(), from, to);
        return from.datesUntil(to).mapToInt(n ->
                bookings.stream().filter(b -> !n.isBefore(b.getCheckIn()) && n.isBefore(b.getCheckOut()))
                        .mapToInt(StayBooking::getQuantity).sum()
              + blocks.stream().filter(k -> !n.isBefore(k.getStartDate()) && n.isBefore(k.getEndDate()))
                        .mapToInt(RoomBlock::getUnits).sum());
    }
}
