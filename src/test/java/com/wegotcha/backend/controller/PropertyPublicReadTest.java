package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.PropertyDTO;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.StayAvailabilityService;
import com.wegotcha.backend.service.SystemSettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

class PropertyPublicReadTest {
    private final PropertyRepository propertyRepo = mock(PropertyRepository.class);
    private final RoomTypeRepository roomRepo = mock(RoomTypeRepository.class);
    private final StayAvailabilityService availability = mock(StayAvailabilityService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final com.wegotcha.backend.service.BlockService blocks = mock(com.wegotcha.backend.service.BlockService.class);
    private final PropertyController controller = new PropertyController(propertyRepo, roomRepo,
            mock(RoomBlockRepository.class), mock(StayBookingRepository.class), availability, currentUser, settings, blocks, com.wegotcha.backend.support.TestStaff.none(), mock(org.springframework.context.ApplicationEventPublisher.class));

    private final User owner = User.builder().id(7L).role(Role.USER).build();
    private final User stranger = User.builder().id(8L).role(Role.USER).build();
    private final LocalDate in = ManilaTime.today().plusDays(3);
    private final LocalDate out = in.plusDays(2);
    private Property full;
    private Property open;
    private RoomType fullRoom;
    private RoomType openRoom;

    @BeforeEach
    void setUp() {
        full = Property.builder().id(1L).owner(owner).name("Full").isVerified(true).isActive(true).build();
        open = Property.builder().id(2L).owner(owner).name("Open").isVerified(true).isActive(true).build();
        fullRoom = RoomType.builder().id(11L).property(full).name("R").pricePerNight(500.0).maxGuests(2).unitCount(1).build();
        openRoom = RoomType.builder().id(12L).property(open).name("R").pricePerNight(700.0).maxGuests(2).unitCount(3).build();
        when(settings.isPropertiesEnabled()).thenReturn(true);
        when(currentUser.getOrNull()).thenReturn(stranger);
        when(propertyRepo.findById(1L)).thenReturn(Optional.of(full));
        when(roomRepo.findByPropertyIdOrderByIdAsc(1L)).thenReturn(List.of(fullRoom));
        when(roomRepo.findByPropertyIdOrderByIdAsc(2L)).thenReturn(List.of(openRoom));
        when(availability.freeUnits(fullRoom, in, out)).thenReturn(0);
        when(availability.freeUnits(openRoom, in, out)).thenReturn(2);
        when(propertyRepo.search(any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(i -> new PageImpl<>(List.of(full, open), i.getArgument(6), 2));
    }

    private static void assertStatus(HttpStatus expected, Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        assertEquals(expected, ex.getStatusCode());
    }

    @Test
    void unverifiedPropertyIsHiddenFromStrangerButVisibleToOwnerAndAdmin() {
        full.setIsVerified(false);
        assertStatus(HttpStatus.NOT_FOUND, () -> controller.get(1L, null, null));

        when(currentUser.getOrNull()).thenReturn(owner);
        assertEquals(1L, controller.get(1L, null, null).getId());

        when(currentUser.getOrNull()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertEquals(1L, controller.get(1L, null, null).getId());
    }

    @Test
    void onlyTheOwnerAndAdminsReadTheExactPlace() {
        full.setLat(15.12345);
        full.setLng(120.67891);
        assertEquals(15.1225, controller.get(1L, null, null).getLat(), 1e-9);
        assertEquals(120.6775, controller.get(1L, null, null).getLng(), 1e-9);
        assertEquals(15.1225, controller.search(null, null, null, null, null, null, null, 0, 20, false).getContent().get(0).getLat(), 1e-9);

        when(currentUser.getOrNull()).thenReturn(owner);
        assertEquals(15.12345, controller.get(1L, null, null).getLat());
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(propertyRepo.findByOwnerIdOrderByIdDesc(7L)).thenReturn(List.of(full));
        assertEquals(15.12345, controller.mine().get(0).getLat());
        when(currentUser.getOrNull()).thenReturn(User.builder().id(1L).role(Role.ADMIN).build());
        assertEquals(15.12345, controller.get(1L, null, null).getLat());
    }

    @Test
    void detailListsBookedNightsButSearchDoesNot() {
        when(availability.bookedNights(eq(fullRoom), eq(ManilaTime.today()), any())).thenReturn(List.of(in));
        assertEquals(List.of(in), controller.get(1L, null, null).getRooms().get(0).getBookedNights());
        assertEquals(List.of(in), controller.get(1L, in, out).getRooms().get(0).getBookedNights());
        assertNull(controller.search(null, null, null, null, null, null, null, 0, 20, false)
                .getContent().get(0).getRooms().get(0).getBookedNights());
    }

    @Test
    void inactivePropertyIsHiddenFromAnonymous() {
        full.setIsActive(false);
        when(currentUser.getOrNull()).thenReturn(null);
        assertStatus(HttpStatus.NOT_FOUND, () -> controller.get(1L, null, null));
    }

    @Test
    void featureDisabledHidesSearchAndDetail() {
        when(settings.isPropertiesEnabled()).thenReturn(false);
        assertStatus(HttpStatus.NOT_FOUND, () -> controller.search(null, null, null, null, null, null, null, 0, 20, false));
        assertStatus(HttpStatus.NOT_FOUND, () -> controller.get(1L, null, null));
    }

    @Test
    void detailWithDatesReportsFreeUnitsPerRoom() {
        PropertyDTO dto = controller.get(1L, in, out);
        assertEquals(0, dto.getRooms().get(0).getFreeUnits());

        assertNull(controller.get(1L, null, null).getRooms().get(0).getFreeUnits());
    }

    @Test
    void detailHidesInactiveRooms() {
        fullRoom.setIsActive(false);
        assertTrue(controller.get(1L, null, null).getRooms().isEmpty());
    }

    @Test
    void badDatesAreRejectedBeforeAvailability() {
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.get(1L, in, in));
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.get(1L, out, in));
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.search(null, null, null, null, out, in, null, 0, 20, false));
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.get(1L, in, in.plusDays(31)));
        verify(availability, never()).freeUnits(any(), any(), any());
    }

    @Test
    void oneDateAloneIsIgnored() {
        assertNull(controller.get(1L, in, null).getRooms().get(0).getFreeUnits());
        verify(availability, never()).freeUnits(any(), any(), any());
    }

    @Test
    void searchDropsPropertyWithNoFreeRoomForTheDates() {
        Page<PropertyDTO> page = controller.search(null, null, null, null, in, out, 2, 0, 20, false);
        assertEquals(List.of(2L), page.getContent().stream().map(PropertyDTO::getId).toList());
        assertEquals(1, page.getTotalElements());
    }

    @Test
    void searchDropsRoomsTooSmallForTheGuests() {
        assertTrue(controller.search(null, null, null, null, in, out, 3, 0, 20, false).getContent().isEmpty());
    }

    @Test
    void searchWithoutDatesListsAllMatches() {
        Page<PropertyDTO> page = controller.search("  ", null, null, null, null, null, null, 0, 20, false);
        assertEquals(2, page.getContent().size());
        verify(propertyRepo).search(eq(""), any(), eq(""), eq(""), any(), isNull(), any());
        verify(availability, never()).freeUnits(any(), any(), any());
    }

    @Test
    void searchHidesBlockedOwners() {
        when(currentUser.getOrNull()).thenReturn(stranger);
        when(blocks.hiddenOwnerIds(stranger)).thenReturn(java.util.Set.of(7L));
        controller.search(null, null, null, null, null, null, null, 0, 20, false);
        verify(propertyRepo).search(any(), any(), any(), any(), eq(java.util.Set.of(7L)), isNull(), any());
    }
}
