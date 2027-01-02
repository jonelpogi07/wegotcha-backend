package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.AdminCatalogPartnerDTO;
import com.wegotcha.backend.dto.AdminStayDTO;
import com.wegotcha.backend.dto.UpdateCatalogPartnerModerationRequest;
import com.wegotcha.backend.dto.UpdateCompletionDeductionRequest;
import com.wegotcha.backend.repository.PropertyRepository;
import com.wegotcha.backend.repository.RoomTypeRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import com.wegotcha.backend.service.AdminAuditService;
import com.wegotcha.backend.service.NotificationService;
import com.wegotcha.backend.service.StayLifecycleService;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminPropertyControllerTest {
    private final PropertyRepository properties = mock(PropertyRepository.class);
    private final RoomTypeRepository rooms = mock(RoomTypeRepository.class);
    private final StayBookingRepository stays = mock(StayBookingRepository.class);
    private final StayLifecycleService lifecycle = mock(StayLifecycleService.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final AdminPropertyController controller =
            new AdminPropertyController(properties, rooms, stays, lifecycle, audit, notifications);

    private final User owner = User.builder().id(7L).firstName("Olive").lastName("Reyes").email("o@x.ph").build();
    private final User guest = User.builder().id(8L).firstName("Gina").build();

    private Property property(boolean verified, boolean active) {
        Property p = Property.builder().id(3L).owner(owner).name("Villa").type(PropertyType.HOTEL)
                .barangay("B").city("C").isVerified(verified).isActive(active)
                .completionGigCoinsDeduction(5).ownerCancellationCount(2).build();
        when(properties.findById(3L)).thenReturn(Optional.of(p));
        when(properties.save(any(Property.class))).thenAnswer(i -> i.getArgument(0));
        when(rooms.findByPropertyIdOrderByIdAsc(3L)).thenReturn(List.of());
        return p;
    }

    private static UpdateCatalogPartnerModerationRequest moderation(boolean verified, boolean active) {
        UpdateCatalogPartnerModerationRequest r = new UpdateCatalogPartnerModerationRequest();
        r.setIsVerified(verified);
        r.setIsActive(active);
        return r;
    }

    @Test
    void deactivatingCancelsUpcomingStaysAndUnverifyingDoesToo() {
        Property p = property(true, true);
        controller.moderateProperty(3L, moderation(false, true));
        verify(lifecycle).cancelFutureForProperty(p, "Property was deactivated by an admin");

        controller.moderateProperty(3L, moderation(true, false));
        verify(lifecycle, times(2)).cancelFutureForProperty(eq(p), anyString());
    }

    @Test
    void reVerifyingDoesNotCancelOrResurrectAnything() {
        Property p = property(false, false);
        controller.moderateProperty(3L, moderation(true, true));

        verify(lifecycle, never()).cancelFutureForProperty(any(), any());
        assertTrue(p.getIsVerified());
        assertTrue(p.getIsActive());
        verify(notifications).notify(eq(owner), isNull(), eq(NotificationType.ACCOUNT), anyString(), anyString(),
                eq("/property-dashboard"), eq("verified-property:3"));
    }

    @Test
    void keepingAPropertyVerifiedDoesNotNotify() {
        property(true, true);
        controller.moderateProperty(3L, moderation(true, true));
        verifyNoInteractions(notifications);
    }

    @Test
    void completionDeductionIsSavedAndAudited() {
        property(true, true);
        UpdateCompletionDeductionRequest r = new UpdateCompletionDeductionRequest();
        r.setCompletionGigCoinsDeduction(12);

        AdminCatalogPartnerDTO dto = controller.updateCompletionDeduction(3L, r);

        assertEquals(12, dto.getCompletionGigCoinsDeduction());
        assertEquals(2, dto.getOwnerCancellationCount());
        verify(audit).record(eq("SET_PROPERTY_DEDUCTION"), eq("PROPERTY"), eq(3L), anyString());
    }

    @Test
    void percentIsSavedWithoutClearingTheFlatField() {
        property(true, true);
        UpdateCompletionDeductionRequest r = new UpdateCompletionDeductionRequest();
        r.setCompletionFeePercent(15);

        AdminCatalogPartnerDTO dto = controller.updateCompletionDeduction(3L, r);

        assertEquals(15, dto.getCompletionFeePercent());
        assertEquals(5, dto.getCompletionGigCoinsDeduction());
    }

    @Test
    void negativeCompletionDeductionIsRejectedByBeanValidation() throws Exception {
        Min min = UpdateCompletionDeductionRequest.class.getDeclaredField("completionGigCoinsDeduction")
                .getAnnotation(Min.class);
        assertNotNull(min);
        assertEquals(0, min.value());
    }

    @Test
    void staysListFiltersByStatus() {
        Page<StayBooking> page = new PageImpl<>(List.of(StayBooking.builder().id(1L).guest(guest)
                .property(Property.builder().id(3L).owner(owner).name("Villa").build())
                .roomType(RoomType.builder().id(5L).name("Deluxe").build())
                .status(StayStatus.CONFIRMED).quantity(1).build()));
        when(stays.adminSearch(eq(StayStatus.CONFIRMED), eq(3L), any(), any(), eq("gina"), any(Pageable.class)))
                .thenReturn(page);

        Page<AdminStayDTO> result = controller.stays(StayStatus.CONFIRMED, 3L, false, null, null, "gina", 0, 20);

        assertEquals(1, result.getTotalElements());
        AdminStayDTO dto = result.getContent().get(0);
        assertEquals(StayStatus.CONFIRMED, dto.getStatus());
        assertEquals("Villa", dto.getPropertyName());
        assertEquals("Olive Reyes", dto.getOwnerName());
        assertEquals("Gina", dto.getGuestName());
        assertEquals("Deluxe", dto.getRoomTypeName());
    }

    @Test
    void adminPropertySearchPassesItsFilters() {
        Property p = property(true, false);
        when(properties.adminSearch(eq("villa"), eq(true), eq(false), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(p)));

        var page = controller.properties(" villa ", true, false, 0, 20);

        assertEquals(1, page.getTotalElements());
        assertEquals("HOTEL", page.getContent().get(0).getCategories().get(0));
    }

    @Test
    void everyHandlerIsAdminOnly() throws Exception {
        for (Method m : AdminPropertyController.class.getDeclaredMethods()) {
            if (!m.isAnnotationPresent(org.springframework.web.bind.annotation.GetMapping.class)
                    && !m.isAnnotationPresent(org.springframework.web.bind.annotation.PatchMapping.class)) continue;
            PreAuthorize gate = m.getAnnotation(PreAuthorize.class);
            assertNotNull(gate, m.getName() + " needs @PreAuthorize");
            assertEquals("hasRole('ADMIN')", gate.value(), m.getName());
        }
    }
}
