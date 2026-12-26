package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.StayBookingDTO;
import com.wegotcha.backend.repository.StayBookingRepository;
import com.wegotcha.backend.service.StayBookingService;
import com.wegotcha.backend.service.StayLifecycleService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StayControllerTest {
    private final StayBookingService bookingService = mock(StayBookingService.class);
    private final StayLifecycleService lifecycle = mock(StayLifecycleService.class);
    private final StayBookingRepository bookingRepo = mock(StayBookingRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final StayController controller = new StayController(bookingService, lifecycle, bookingRepo, currentUser, com.wegotcha.backend.support.TestStaff.none(), org.mockito.Mockito.mock(com.wegotcha.backend.repository.PropertyRepository.class));

    private final User owner = User.builder().id(7L).firstName("Olive").build();
    private final User otherOwner = User.builder().id(17L).firstName("Ben").build();
    private final User guest = User.builder().id(8L).firstName("Gina").build();
    private final User otherGuest = User.builder().id(18L).firstName("Pia").build();
    private final User stranger = User.builder().id(9L).build();

    private StayBooking stay(Long id, User propertyOwner, User bookingGuest, StayStatus status) {
        Property property = Property.builder().id(id + 100).owner(propertyOwner).name("Villa " + id).build();
        RoomType room = RoomType.builder().id(id + 200).property(property).name("Deluxe").build();
        return StayBooking.builder().id(id).guest(bookingGuest).property(property).roomType(room).status(status)
                .quantity(1).guests(2).checkIn(java.time.LocalDate.now().plusDays(2))
                .checkOut(java.time.LocalDate.now().plusDays(4)).totalPrice(100.0).build();
    }

    @Test
    void ownerMineSpansAllTheirProperties() {
        StayBooking a = stay(1L, owner, guest, StayStatus.CONFIRMED);
        StayBooking b = stay(2L, owner, otherGuest, StayStatus.COMPLETED);
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(bookingRepo.findByPropertyOwnerIdOrderByCheckInAsc(7L)).thenReturn(List.of(a, b));

        List<StayBookingDTO> mine = controller.mine("owner", null);

        assertEquals(List.of(1L, 2L), mine.stream().map(StayBookingDTO::getId).toList());
        verify(bookingRepo, never()).findByPropertyOwnerIdOrderByCheckInAsc(17L);
    }

    @Test
    void guestMineExcludesOtherGuestsAndFiltersByStatus() {
        StayBooking mine = stay(1L, owner, guest, StayStatus.CONFIRMED);
        when(currentUser.requireNonAdmin()).thenReturn(guest);
        when(bookingRepo.findByGuestIdOrderByCheckInDesc(8L)).thenReturn(List.of(mine));

        assertEquals(1, controller.mine("guest", null).size());
        assertTrue(controller.mine("guest", StayStatus.CANCELLED).isEmpty());
        verify(bookingRepo, never()).findByGuestIdOrderByCheckInDesc(18L);
    }

    @Test
    void onlyTheGuestSeesTheHostGcashAndOnlyWhileThereIsSomethingToPay() {
        owner.setGcashAccountName("Olive");
        owner.setGcashNumber("09170000007");
        owner.setGcashQrUrl("qr");
        StayBooking booking = stay(1L, owner, guest, StayStatus.AWAITING_PAYMENT);
        when(bookingRepo.findById(1L)).thenReturn(Optional.of(booking));
        when(currentUser.get()).thenReturn(guest);
        assertEquals("09170000007", controller.get(1L).getHostGcashNumber());
        booking.setStatus(StayStatus.PENDING);
        assertNull(controller.get(1L).getHostGcashNumber());
        booking.setStatus(StayStatus.CANCELLED);
        assertNull(controller.get(1L).getHostGcashNumber());
        booking.setStatus(StayStatus.AWAITING_PAYMENT);
        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertNull(controller.get(1L).getHostGcashNumber());
    }

    @Test
    void singleStayIsHiddenFromStrangersButVisibleToBothPartiesAndAdmin() {
        StayBooking booking = stay(1L, owner, guest, StayStatus.CONFIRMED);
        when(bookingRepo.findById(1L)).thenReturn(Optional.of(booking));

        when(currentUser.get()).thenReturn(stranger);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.get(1L));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());

        when(currentUser.get()).thenReturn(guest);
        assertEquals(1L, controller.get(1L).getId());

        when(currentUser.get()).thenReturn(owner);
        assertEquals(1L, controller.get(1L).getId());

        when(currentUser.get()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertEquals(1L, controller.get(1L).getId());
    }

    @Test
    void cancelOnlyDelegatesAndNeverReadsTheBookingItself() {
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(lifecycle.cancel(owner, 1L, "Flooding")).thenReturn(stay(1L, owner, guest, StayStatus.CANCELLED));
        var request = new com.wegotcha.backend.dto.CancelStayRequest();
        request.setReason("Flooding");

        assertEquals(1L, controller.cancel(1L, request).getId());

        verifyNoInteractions(bookingRepo);
    }

    @Test
    void counterAndAcceptCounterDelegateAndReturnTheBooking() {
        StayBooking booking = stay(1L, owner, guest, StayStatus.PENDING);
        booking.setCounterTotal(90.0);
        booking.setCounterParty(com.wegotcha.backend.domain.StayCounterParty.OWNER);
        booking.setCounterRound(1);
        booking.setOriginalTotal(100.0);
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(bookingRepo.findById(1L)).thenReturn(Optional.of(booking));
        var req = new com.wegotcha.backend.dto.StayCounterRequest();
        req.setTotalPrice(90.0);
        req.setNote("Weekday");

        StayBookingDTO dto = controller.counter(1L, req);

        verify(lifecycle).counter(owner, 1L, 90.0, "Weekday", null);
        assertEquals(90.0, dto.getCounterTotal());
        assertEquals("OWNER", dto.getCounterParty());
        assertEquals(1, dto.getCounterRound());
        assertEquals(100.0, dto.getOriginalTotal());

        when(currentUser.requireNonAdmin()).thenReturn(guest);
        controller.acceptCounter(1L, null);
        verify(lifecycle).acceptCounter(guest, 1L, null);
    }
}
