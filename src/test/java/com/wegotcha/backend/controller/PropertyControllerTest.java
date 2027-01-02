package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.StayAvailabilityService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class PropertyControllerTest {
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final PropertyRepository propertyRepo = mock(PropertyRepository.class);
    private final RoomTypeRepository roomRepo = mock(RoomTypeRepository.class);
    private final RoomBlockRepository blockRepo = mock(RoomBlockRepository.class);
    private final StayBookingRepository bookingRepo = mock(StayBookingRepository.class);
    private final StayAvailabilityService availability = mock(StayAvailabilityService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final PropertyController controller = new PropertyController(
            propertyRepo, roomRepo, blockRepo, bookingRepo, availability, currentUser,
            mock(com.wegotcha.backend.service.SystemSettingsService.class), mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(org.springframework.context.ApplicationEventPublisher.class));

    private final User owner = User.builder().id(7L).idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();
    private final Property property = Property.builder().id(3L).owner(owner).build();
    private final RoomType room = RoomType.builder().id(5L).property(property).unitCount(3).build();
    private final LocalDate today = ManilaTime.today();

    private void asOwner() {
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(propertyRepo.findById(3L)).thenReturn(Optional.of(property));
        when(roomRepo.findById(5L)).thenReturn(Optional.of(room));
        when(roomRepo.findByIdForUpdate(5L)).thenReturn(Optional.of(room));
        when(roomRepo.save(any(RoomType.class))).thenAnswer(i -> i.getArgument(0));
        when(propertyRepo.save(any(Property.class))).thenAnswer(i -> i.getArgument(0));
    }

    private CreatePropertyRequest createReq() throws Exception {
        return mapper.readValue("{\"name\":\"Villa\",\"type\":\"" + PropertyType.values()[0]
                + "\",\"barangay\":\"B\",\"city\":\"C\",\"completionGigCoinsDeduction\":50,\"isVerified\":true}",
                CreatePropertyRequest.class);
    }

    private RoomTypeRequest roomReq(int units, Boolean active) {
        RoomTypeRequest r = new RoomTypeRequest();
        r.setName("Deluxe");
        r.setPricePerNight(1000.0);
        r.setMaxGuests(2);
        r.setUnitCount(units);
        r.setIsActive(active);
        return r;
    }

    private static void assertStatus(HttpStatus expected, Runnable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call::run);
        assertEquals(expected, ex.getStatusCode());
    }

    @Test
    void nonOwnerUpdateIsForbidden() throws Exception {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(99L).build());
        when(propertyRepo.findById(3L)).thenReturn(Optional.of(property));
        UpdatePropertyRequest req = mapper.readValue("{\"name\":\"X\",\"type\":\"" + PropertyType.values()[0]
                + "\",\"barangay\":\"B\",\"city\":\"C\"}", UpdatePropertyRequest.class);
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.update(3L, req));
    }

    private UpdatePropertyRequest downpayment(String percent) throws Exception {
        return mapper.readValue("{\"name\":\"X\",\"type\":\"" + PropertyType.values()[0]
                + "\",\"barangay\":\"B\",\"city\":\"C\"" + (percent == null ? "" : ",\"downpaymentPercent\":" + percent) + "}",
                UpdatePropertyRequest.class);
    }

    @Test
    void aDownpaymentNeedsAGcashAccountAndAnOfferedPercent() throws Exception {
        asOwner();
        UpdatePropertyRequest thirty = downpayment("30");
        assertStatus(HttpStatus.CONFLICT, () -> controller.update(3L, thirty));
        owner.setGcashAccountName("Olive");
        owner.setGcashNumber("09170000007");
        owner.setGcashQrUrl("qr");
        assertEquals(30, controller.update(3L, thirty).getDownpaymentPercent());
        UpdatePropertyRequest odd = downpayment("99");
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.update(3L, odd));
        assertEquals(30, controller.update(3L, downpayment(null)).getDownpaymentPercent()); // older apps do not send it
        assertEquals(0, controller.update(3L, downpayment("0")).getDownpaymentPercent());
    }

    @Test
    void listingAPropertyNeedsAVerifiedId() throws Exception {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(7L).build());
        CreatePropertyRequest req = createReq();
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.create(req));
    }

    @Test
    void createIgnoresDeductionAndVerifiedAndAllowsSecondProperty() throws Exception {
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(propertyRepo.save(any(Property.class))).thenAnswer(i -> i.getArgument(0));

        controller.create(createReq());
        controller.create(createReq());

        ArgumentCaptor<Property> saved = ArgumentCaptor.forClass(Property.class);
        verify(propertyRepo, times(2)).save(saved.capture());
        saved.getAllValues().forEach(p -> {
            assertEquals(0, p.getCompletionGigCoinsDeduction());
            assertFalse(p.getIsVerified());
        });
    }

    @Test
    void lowerUnitCountBelowFutureHeldIs409() {
        asOwner();
        when(availability.maxHeld(eq(room), any(), any())).thenReturn(2);
        assertStatus(HttpStatus.CONFLICT, () -> controller.updateRoom(3L, 5L, roomReq(1, null)));
        assertEquals(3, room.getUnitCount());
    }

    @Test
    void lowerUnitCountWithinHeldSucceeds() {
        asOwner();
        when(availability.maxHeld(eq(room), any(), any())).thenReturn(2);
        controller.updateRoom(3L, 5L, roomReq(2, null));
        assertEquals(2, room.getUnitCount());
    }

    @Test
    void blockThatExceedsFreeUnitsIs409() {
        asOwner();
        when(availability.maxHeld(eq(room), any(), any())).thenReturn(2);
        RoomBlockRequest req = new RoomBlockRequest();
        req.setStartDate(today.plusDays(2));
        req.setEndDate(today.plusDays(4));
        req.setUnits(2); // 2 held + 2 > 3 units
        assertStatus(HttpStatus.CONFLICT, () -> controller.createBlock(3L, 5L, req));
        verify(blockRepo, never()).save(any());
    }

    @Test
    void blockWithinFreeUnitsIsSavedAndBadRangeIs400() {
        asOwner();
        when(availability.maxHeld(eq(room), any(), any())).thenReturn(1);
        when(blockRepo.save(any(RoomBlock.class))).thenAnswer(i -> i.getArgument(0));
        RoomBlockRequest req = new RoomBlockRequest();
        req.setStartDate(today.plusDays(2));
        req.setEndDate(today.plusDays(4));
        req.setUnits(2);
        controller.createBlock(3L, 5L, req);
        verify(blockRepo).save(any(RoomBlock.class));

        req.setEndDate(today.plusDays(2));
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.createBlock(3L, 5L, req));
    }

    @Test
    void roomWithFutureBookingCannotBeDeletedOrDeactivated() {
        asOwner();
        when(bookingRepo.existsFutureByRoomTypeId(eq(5L), any())).thenReturn(true);
        assertStatus(HttpStatus.CONFLICT, () -> controller.deleteRoom(3L, 5L));
        assertStatus(HttpStatus.CONFLICT, () -> controller.updateRoom(3L, 5L, roomReq(3, false)));
        verify(roomRepo, never()).delete(any());
    }

    @Test
    void propertyWithFutureBookingCannotBeDeletedOrDeactivated() throws Exception {
        asOwner();
        when(bookingRepo.existsFutureByPropertyId(eq(3L), any())).thenReturn(true);
        UpdatePropertyRequest req = mapper.readValue("{\"name\":\"X\",\"type\":\"" + PropertyType.values()[0]
                + "\",\"barangay\":\"B\",\"city\":\"C\",\"isActive\":false}", UpdatePropertyRequest.class);
        assertStatus(HttpStatus.CONFLICT, () -> controller.delete(3L));
        assertStatus(HttpStatus.CONFLICT, () -> controller.update(3L, req));
    }

    @Test
    void propertyWithOnlyPastBookingsIsDeactivatedNotDeleted() {
        asOwner();
        when(bookingRepo.existsByPropertyId(3L)).thenReturn(true);
        controller.delete(3L);
        assertFalse(property.getIsActive());
        verify(propertyRepo, never()).delete(any());
    }

    @Test
    void propertyAndRoomWithoutBookingsAreHardDeleted() {
        asOwner();
        controller.delete(3L);
        verify(propertyRepo).delete(property);
        controller.deleteRoom(3L, 5L);
        verify(roomRepo).delete(room);
    }

    @Test
    void roomOfAnotherPropertyIs404() {
        asOwner();
        room.setProperty(Property.builder().id(4L).owner(owner).build());
        assertStatus(HttpStatus.NOT_FOUND, () -> controller.deleteRoom(3L, 5L));
        verify(bookingRepo, never()).existsFutureByRoomTypeId(anyLong(), any());
    }

    @Test
    void updateRoomLocksRoomBeforeCheckingCapacity() {
        asOwner();
        when(availability.maxHeld(eq(room), any(), any())).thenReturn(1);
        controller.updateRoom(3L, 5L, roomReq(2, null));
        org.mockito.InOrder order = inOrder(roomRepo, availability);
        order.verify(roomRepo).findByIdForUpdate(5L);
        order.verify(availability).maxHeld(eq(room), any(), any());
    }

    @Test
    void updateRoomOfAnotherPropertyIs404AndNothingIsWritten() {
        asOwner();
        room.setProperty(Property.builder().id(4L).owner(owner).build());
        assertStatus(HttpStatus.NOT_FOUND, () -> controller.updateRoom(3L, 5L, roomReq(2, null)));
        verify(roomRepo, never()).save(any());
        verify(availability, never()).maxHeld(any(), any(), any());
    }

    @Test
    void nonOwnerUpdateRoomAndCreateBlockAre403AndLockComesFirst() {
        asOwner();
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(99L).build());
        RoomBlockRequest b = new RoomBlockRequest();
        b.setStartDate(today.plusDays(2));
        b.setEndDate(today.plusDays(4));
        b.setUnits(1);
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.updateRoom(3L, 5L, roomReq(2, null)));
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.createBlock(3L, 5L, b));
        verify(roomRepo, times(2)).findByIdForUpdate(5L); // lock-first, then ownership check
        verify(roomRepo, never()).findById(anyLong());    // no pre-lock load that could go stale
        verify(roomRepo, never()).save(any());
        verify(blockRepo, never()).save(any());
    }

    @Test
    void createBlockOfAnotherPropertyIs404() {
        asOwner();
        room.setProperty(Property.builder().id(4L).owner(owner).build());
        RoomBlockRequest b = new RoomBlockRequest();
        b.setStartDate(today.plusDays(2));
        b.setEndDate(today.plusDays(4));
        b.setUnits(1);
        assertStatus(HttpStatus.NOT_FOUND, () -> controller.createBlock(3L, 5L, b));
        verify(blockRepo, never()).save(any());
    }

    @Test
    void ownerReactivationGoesBackToAdminReview() throws Exception {
        asOwner();
        property.setIsActive(false);
        property.setIsVerified(true);
        UpdatePropertyRequest req = mapper.readValue("{\"name\":\"X\",\"type\":\"" + PropertyType.values()[0]
                + "\",\"barangay\":\"B\",\"city\":\"C\",\"isActive\":true}", UpdatePropertyRequest.class);
        controller.update(3L, req);
        assertTrue(property.getIsActive());
        assertFalse(property.getIsVerified());
    }

    @Test
    void ownerEditOfAnActivePropertyKeepsVerification() throws Exception {
        asOwner();
        property.setIsVerified(true);
        UpdatePropertyRequest req = mapper.readValue("{\"name\":\"X\",\"type\":\"" + PropertyType.values()[0]
                + "\",\"barangay\":\"B\",\"city\":\"C\",\"isActive\":true}", UpdatePropertyRequest.class);
        controller.update(3L, req);
        assertTrue(property.getIsVerified());
    }

    @Test
    void deleteRoomLocksRoomFirst() {
        asOwner();
        controller.deleteRoom(3L, 5L);
        verify(roomRepo).findByIdForUpdate(5L);
        verify(roomRepo, never()).findById(5L);
    }
}
