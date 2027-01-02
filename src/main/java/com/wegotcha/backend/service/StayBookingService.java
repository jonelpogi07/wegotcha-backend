package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateStayRequest;
import com.wegotcha.backend.dto.StayBookingDTO;
import com.wegotcha.backend.mapper.StayMapper;
import com.wegotcha.backend.repository.RoomTypeRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class StayBookingService {
    public static final int MAX_NIGHTS = 30;
    public static final int MAX_ADVANCE_DAYS = 365;

    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.ENGLISH);
    private final RoomTypeRepository roomTypeRepo;
    private final StayBookingRepository bookingRepo;
    private final StayAvailabilityService availability;
    private final SystemSettingsService settings;
    private final ChatNotificationService chatNotifications;
    private final BlockService blockService;
    private final LowBalanceNotifier lowBalance;
    private final BusinessStaffService staff;
    private final OpenFees openFees;
    private final com.wegotcha.backend.repository.UserRepository userRepo;

    @Transactional
    public StayBookingDTO book(User guest, CreateStayRequest req) {
        if (!settings.isPropertiesEnabled()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        PhoneCheckService.requirePhone(guest);
        LocalDate today = ManilaTime.today();
        long nights = requireValidStay(req.getCheckIn(), req.getCheckOut());
        if (req.getCheckIn().isBefore(today)) throw badRequest("checkIn cannot be in the past");
        if (req.getCheckIn().isAfter(today.plusDays(MAX_ADVANCE_DAYS))) {
            throw badRequest("checkIn is too far ahead (max " + MAX_ADVANCE_DAYS + " days)");
        }
        if (req.getQuantity() < 1 || req.getGuests() < 1) throw badRequest("quantity and guests must be at least 1");

        userRepo.findByIdForUpdate(guest.getId());
        SystemSettingsService.requireFewWaiting(settings.getMaxWaitingStays(), bookingRepo.countByGuestIdAndStatus(guest.getId(), StayStatus.PENDING), "stays");
        // Lock first: the row lock serialises concurrent bookings of this room, and any earlier load
        // would leave Hibernate serving a stale instance instead of the locked one.
        RoomType room = roomTypeRepo.findByIdForUpdate(req.getRoomTypeId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Property property = room.getProperty();
        if (!Boolean.TRUE.equals(room.getIsActive()) || !Boolean.TRUE.equals(property.getIsVerified())
                || !Boolean.TRUE.equals(property.getIsActive()) || property.getOwner().getRole() == Role.ADMIN
                || com.wegotcha.backend.common.CurrentUser.suspended(property.getOwner())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (com.wegotcha.backend.common.CurrentUser.paused(property.getOwner())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This property can't take bookings right now");
        }
        if (property.getOwner().getId().equals(guest.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot book your own property");
        }
        staff.refuseOwnWorkplace(BusinessKind.PROPERTY, property.getId(), guest);
        if (blockService.isBlocked(guest.getId(), property.getOwner().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot do this with a user you blocked, or who blocked you");
        }
        if (req.getGuests() > room.getMaxGuests() * req.getQuantity()) {
            throw badRequest("Too many guests for " + req.getQuantity() + " room(s)");
        }
        if (availability.freeUnits(room, req.getCheckIn(), req.getCheckOut()) < req.getQuantity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Not enough rooms free for those dates");
        }
        double total = room.getPricePerNight() * nights * req.getQuantity();
        requireOwnerCanCover(property, total);
        int serviceFeePercent = ServiceFee.percent(property.getCompletionFeePercent());
        double serviceFee = ServiceFee.amount(total, serviceFeePercent);
        StayBooking booking = StayBooking.builder()
                .guest(guest).property(property).roomType(room)
                .quantity(req.getQuantity()).guests(req.getGuests())
                .checkIn(req.getCheckIn()).checkOut(req.getCheckOut())
                .paymentMethod(req.getPaymentMethod())
                .totalPrice(room.getPricePerNight() * nights * req.getQuantity())
                .serviceFeePercent(serviceFeePercent)
                .serviceFee(serviceFee)
                .originalTotal(room.getPricePerNight() * nights * req.getQuantity())
                .status(StayStatus.PENDING)
                .downpaymentPercent(property.getDownpaymentPercent())
                .build();
        booking.rememberPlace();
        booking.setDownpaymentAmount(StayDownpayment.amount(booking));
        booking = bookingRepo.save(booking);
        chatNotifications.postStayNotice(booking, fullName(guest) + " requested " + room.getName() + " \u00D7"
                + req.getQuantity() + ", " + req.getCheckIn().format(DAY) + " \u2013 " + req.getCheckOut().format(DAY)
                + ". Confirm or decline the request.", property.getOwner());
        return StayMapper.toDto(booking, guest);
    }

    /** Same rule as store orders: this stay's fee plus the fees of the owner's other open work must fit the owner's balance. */
    private void requireOwnerCanCover(Property property, double total) {
        long required = ServiceFee.amount(total, property.getCompletionFeePercent()) + openFees.of(property.getOwner().getId(), 0L);
        Integer balance = property.getOwner().getGigCoins();
        if (required > (balance == null ? 0 : balance)) {
            lowBalance.refused(property.getOwner(), "bookings", "A guest tried to book " + property.getName());
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This property can't take bookings right now");
        }
    }

    private static String fullName(User user) {
        return ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
    }

    /** Nights in [checkIn, checkOut); 400 unless 1..MAX_NIGHTS. Callers must run this before StayAvailabilityService. */
    public static long requireValidStay(LocalDate checkIn, LocalDate checkOut) {
        if (!checkOut.isAfter(checkIn)) throw badRequest("checkOut must be after checkIn");
        long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights > MAX_NIGHTS) throw badRequest("Stays are limited to " + MAX_NIGHTS + " nights");
        return nights;
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
