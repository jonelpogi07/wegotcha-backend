package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateStayRequest;
import com.wegotcha.backend.dto.StayBookingDTO;
import com.wegotcha.backend.repository.RoomTypeRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StayBookingServiceTest {
    private final RoomTypeRepository roomRepo = mock(RoomTypeRepository.class);
    private final StayBookingRepository bookingRepo = mock(StayBookingRepository.class);
    private final StayAvailabilityService availability = mock(StayAvailabilityService.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final ChatNotificationService chatNotifications = mock(ChatNotificationService.class);
    private final BlockService blocks = mock(BlockService.class);
    private final LowBalanceNotifier lowBalance = mock(LowBalanceNotifier.class);
    private final OpenFees openFees = mock(OpenFees.class);
    private final StayBookingService service = new StayBookingService(roomRepo, bookingRepo, availability, settings, chatNotifications, blocks, lowBalance, com.wegotcha.backend.support.TestStaff.none(), openFees, org.mockito.Mockito.mock(com.wegotcha.backend.repository.UserRepository.class));

    private static final LocalDate TODAY = ManilaTime.today();
    private final User owner = User.builder().id(7L).firstName("Olive").phone("09170000007").build();
    private final User guest = User.builder().id(8L).firstName("Gina").lastName("G").profileImage("a.png").phone("09170000008").build();
    private Property property;
    private RoomType room;

    @BeforeEach
    void setUp() {
        property = Property.builder().id(3L).owner(owner).name("Villa").type(PropertyType.values()[0])
                .city("C").barangay("B").isVerified(true).isActive(true).build();
        room = RoomType.builder().id(5L).property(property).name("Deluxe").pricePerNight(800.0)
                .maxGuests(2).unitCount(4).isActive(true).build();
        owner.setGigCoins(100000);
        when(settings.isPropertiesEnabled()).thenReturn(true);
        when(roomRepo.findByIdForUpdate(5L)).thenReturn(Optional.of(room));
        when(availability.freeUnits(eq(room), any(), any())).thenReturn(4);
        when(bookingRepo.save(any(StayBooking.class))).thenAnswer(i -> {
            StayBooking b = i.getArgument(0);
            b.setId(99L);
            return b;
        });
    }

    private static CreateStayRequest req(LocalDate in, LocalDate out, int qty, int guests) {
        CreateStayRequest r = new CreateStayRequest();
        r.setRoomTypeId(5L);
        r.setCheckIn(in);
        r.setCheckOut(out);
        r.setQuantity(qty);
        r.setGuests(guests);
        r.setPaymentMethod(PaymentMethod.CASH);
        return r;
    }

    private static CreateStayRequest validReq() {
        return req(TODAY.plusDays(2), TODAY.plusDays(5), 2, 3);
    }

    @Test
    void theRequestSavesTheDownpaymentTheGuestSaw() {
        property.setDownpaymentPercent(30);
        StayBookingDTO dto = service.book(guest, validReq()); // 4,800 + 480 fee
        assertEquals(30, dto.getDownpaymentPercent());
        assertEquals(1584.0, dto.getDownpaymentAmount());
        assertEquals(StayStatus.PENDING, dto.getStatus());
        assertNull(dto.getHostGcashNumber());
    }

    @Test
    void ownerWhoCannotCoverThisAndOpenStaysIsRefusedAndNotified() {
        owner.setGigCoins(500); // this stay 480 + open 100
        when(openFees.of(7L, 0L)).thenReturn(100L);
        assertStatus(HttpStatus.CONFLICT, validReq(), guest);
        verify(lowBalance).refused(owner, "bookings", "A guest tried to book Villa");
    }

    @Test
    void ownerWhoCoversThisAndOpenStaysIsAllowed() {
        owner.setGigCoins(580);
        when(openFees.of(7L, 0L)).thenReturn(100L);
        service.book(guest, validReq());
        verify(bookingRepo).save(any(StayBooking.class));
        verifyNoInteractions(lowBalance);
    }

    @Test
    void refusalMessageHidesTheBalance() {
        owner.setGigCoins(0);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.book(guest, validReq()));
        assertEquals("This property can't take bookings right now", ex.getReason());
    }

    private void assertStatus(HttpStatus expected, CreateStayRequest r, User who) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.book(who, r));
        assertEquals(expected, ex.getStatusCode());
        verify(bookingRepo, never()).save(any());
    }

    @Test
    void happyPathSavesPendingRequestWithSnapshotTotal() {
        StayBookingDTO dto = service.book(guest, validReq());

        ArgumentCaptor<StayBooking> saved = ArgumentCaptor.forClass(StayBooking.class);
        verify(bookingRepo).save(saved.capture());
        StayBooking b = saved.getValue();
        assertEquals(StayStatus.PENDING, b.getStatus());
        assertFalse(b.isNegotiable());
        assertEquals(800.0 * 3 * 2, b.getTotalPrice());
        assertSame(guest, b.getGuest());
        assertSame(property, b.getProperty());
        assertSame(room, b.getRoomType());
        assertEquals(99L, dto.getId());
        assertEquals(3, dto.getNights());
        assertEquals(4800.0, dto.getTotalPrice());
        assertEquals(10, b.getServiceFeePercent());
        assertEquals(480.0, b.getServiceFee());
        assertEquals(480.0, dto.getServiceFee());
        assertEquals(5280.0, dto.getClientTotal());
        assertEquals(7L, dto.getOwnerId());
        assertEquals("Gina G", dto.getGuest().getFullName());
        assertEquals("Deluxe", dto.getRoomType().getName());
        assertEquals("Villa", dto.getProperty().getName());
        var day = java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.ENGLISH);
        verify(chatNotifications).postStayNotice(b, "Gina G requested Deluxe \u00D72, " + day.format(TODAY.plusDays(2))
                + " \u2013 " + day.format(TODAY.plusDays(5)) + ". Confirm or decline the request.", owner);
        assertEquals(ChatNotificationService.stayThreadId(99L), dto.getThreadId());
        assertFalse(dto.getCancelledByOwner());
    }

    @Test
    void locksRoomBeforeCountingAndNeverPlainLoadsIt() {
        service.book(guest, validReq());

        InOrder order = inOrder(roomRepo, availability, bookingRepo);
        order.verify(roomRepo).findByIdForUpdate(5L);
        order.verify(availability).freeUnits(room, TODAY.plusDays(2), TODAY.plusDays(5));
        order.verify(bookingRepo).save(any());
        verify(roomRepo, never()).findById(anyLong());
    }

    @Test
    void notEnoughFreeUnitsIsConflict() {
        when(availability.freeUnits(eq(room), any(), any())).thenReturn(1);
        assertStatus(HttpStatus.CONFLICT, validReq(), guest);
        verify(chatNotifications, never()).postStayNotice(any(), any(), any());
    }

    static Stream<Arguments> badRequests() {
        return Stream.of(
                Arguments.of("checkOut == checkIn", req(TODAY.plusDays(2), TODAY.plusDays(2), 1, 1)),
                Arguments.of("checkOut < checkIn", req(TODAY.plusDays(3), TODAY.plusDays(2), 1, 1)),
                Arguments.of("quantity 0", req(TODAY.plusDays(2), TODAY.plusDays(3), 0, 1)),
                Arguments.of("guests 0", req(TODAY.plusDays(2), TODAY.plusDays(3), 1, 0)),
                Arguments.of("guests > maxGuests x quantity", req(TODAY.plusDays(2), TODAY.plusDays(3), 2, 5)),
                Arguments.of("checkIn yesterday", req(TODAY.minusDays(1), TODAY.plusDays(1), 1, 1)),
                Arguments.of("31 nights", req(TODAY.plusDays(1), TODAY.plusDays(32), 1, 1)),
                Arguments.of("checkIn today + 366", req(TODAY.plusDays(366), TODAY.plusDays(367), 1, 1)));
    }

    @ParameterizedTest(name = "{0} -> 400")
    @MethodSource("badRequests")
    void invalidInputIsBadRequestAndNeverReachesAvailability(String name, CreateStayRequest r) {
        assertStatus(HttpStatus.BAD_REQUEST, r, guest);
        verify(availability, never()).freeUnits(any(), any(), any());
    }

    @Test
    void checkInTodayAndBoundariesSucceed() {
        service.book(guest, req(TODAY, TODAY.plusDays(30), 1, 2));
        service.book(guest, req(TODAY.plusDays(365), TODAY.plusDays(366), 1, 1));
        verify(bookingRepo, times(2)).save(any());
    }

    @Test
    void ownerCannotBookOwnProperty() {
        assertStatus(HttpStatus.FORBIDDEN, validReq(), owner);
    }

    @Test
    void blockedGuestCannotBook() {
        when(blocks.isBlocked(guest.getId(), owner.getId())).thenReturn(true);
        assertStatus(HttpStatus.FORBIDDEN, validReq(), guest);
        verify(bookingRepo, never()).save(any());
    }

    @Test
    void unverifiedPropertyIsNotFound() {
        property.setIsVerified(false);
        assertStatus(HttpStatus.NOT_FOUND, validReq(), guest);
    }

    @Test
    void inactivePropertyIsNotFound() {
        property.setIsActive(false);
        assertStatus(HttpStatus.NOT_FOUND, validReq(), guest);
    }

    @Test
    void inactiveRoomIsNotFound() {
        room.setIsActive(false);
        assertStatus(HttpStatus.NOT_FOUND, validReq(), guest);
    }

    @Test
    void missingRoomIsNotFound() {
        when(roomRepo.findByIdForUpdate(5L)).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, validReq(), guest);
    }

    @Test
    void featureDisabledIsNotFound() {
        when(settings.isPropertiesEnabled()).thenReturn(false);
        assertStatus(HttpStatus.NOT_FOUND, validReq(), guest);
    }

    @Test
    void aBookingNeedsTheGuestsNumber() {
        guest.setPhone(null);
        assertStatus(HttpStatus.BAD_REQUEST, validReq(), guest);
        verify(roomRepo, never()).findByIdForUpdate(any());
    }

    @Test
    void theHostGetsTheGuestsNumberOnlyWhileTheStayIsOn() {
        StayBooking b = StayBooking.builder().id(1L).property(property).roomType(room).guest(guest)
            .checkIn(TODAY).checkOut(TODAY.plusDays(1)).totalPrice(800.0).build();
        for (StayStatus status : StayStatus.values()) {
            b.setStatus(status);
            boolean on = status == StayStatus.CONFIRMED || status == StayStatus.CHECKED_IN;
            assertEquals(on ? "09170000008" : null, com.wegotcha.backend.mapper.StayMapper.toDto(b, guest).getGuest().getPhone(), status.name());
        }
    }
    @Test
    void theBookingCarriesTheStaysPinOnlyWhileTheStayIsOn() {
        property.setLat(15.27);
        property.setLng(120.56);
        StayBooking b = StayBooking.builder().id(1L).property(property).roomType(room).guest(guest)
            .checkIn(TODAY).checkOut(TODAY.plusDays(1)).totalPrice(800.0).build();
        for (StayStatus status : StayStatus.values()) {
            b.setStatus(status);
            var pin = com.wegotcha.backend.mapper.StayMapper.toDto(b, guest).getProperty().getLocation();
            boolean on = status == StayStatus.CONFIRMED || status == StayStatus.CHECKED_IN;
            assertEquals(on ? 15.27 : null, pin == null ? null : pin.getLat(), status.name());
        }
        property.setLat(null);
        b.setStatus(StayStatus.CONFIRMED);
        assertEquals(null, com.wegotcha.backend.mapper.StayMapper.toDto(b, guest).getProperty().getLocation());
    }

    @Test
    void theBookingShowsTheRoomsFirstPhoto() {
        StayBooking b = StayBooking.builder().id(1L).property(property).roomType(room).guest(guest).status(StayStatus.PENDING)
            .checkIn(TODAY).checkOut(TODAY.plusDays(1)).totalPrice(800.0).build();
        room.setPhotos(List.of());
        assertEquals(null, com.wegotcha.backend.mapper.StayMapper.toDto(b, guest).getRoomType().getPhoto());
        room.setPhotos(List.of("", "bed.jpg", "bath.jpg"));
        assertEquals("bed.jpg", com.wegotcha.backend.mapper.StayMapper.toDto(b, guest).getRoomType().getPhoto());
    }
}
