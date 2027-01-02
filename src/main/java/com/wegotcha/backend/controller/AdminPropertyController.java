package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.PropertyRepository;
import com.wegotcha.backend.repository.RoomTypeRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import com.wegotcha.backend.service.AdminAuditService;
import com.wegotcha.backend.service.NotificationService;
import com.wegotcha.backend.service.StayLifecycleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminPropertyController {
    private final PropertyRepository propertyRepo;
    private final RoomTypeRepository roomTypeRepo;
    private final StayBookingRepository stayRepo;
    private final StayLifecycleService stayLifecycleService;
    private final AdminAuditService adminAuditService;
    private final NotificationService notifications;

    @GetMapping("/properties")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public Page<AdminCatalogPartnerDTO> properties(@RequestParam(required = false) String q,
                                                   @RequestParam(required = false) Boolean verified,
                                                   @RequestParam(required = false) Boolean active,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), Sort.by(Sort.Order.desc("createdAt")));
        return propertyRepo.adminSearch(q == null ? "" : q.trim(), verified, active, pageable)
                .map(p -> toAdminDto(p, false));
    }

    @GetMapping("/properties/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public AdminCatalogPartnerDTO property(@PathVariable Long id) {
        return toAdminDto(propertyRepo.findById(id)
                .orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND)), true);
    }

    /** Deactivating or unverifying cancels the property's still-upcoming confirmed stays. */
    @PatchMapping("/properties/{id}/moderation")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO moderateProperty(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCatalogPartnerModerationRequest request) {
        Property property = propertyRepo.findById(id)
                .orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        if (!Boolean.TRUE.equals(property.getIsVerified()) && Boolean.TRUE.equals(request.getIsVerified())) {
            notifications.notify(property.getOwner(), null, NotificationType.ACCOUNT, "Property verified",
                    "Your property \"" + property.getName() + "\" was verified by an admin.",
                    "/property-dashboard", "verified-property:" + id);
        }
        property.setIsVerified(request.getIsVerified());
        property.setIsActive(request.getIsActive());
        property.setUpdatedAt(ManilaTime.now());
        adminAuditService.record("MODERATE_PROPERTY", "PROPERTY", id,
                "verified=" + request.getIsVerified() + " active=" + request.getIsActive());
        if (!request.getIsVerified() || !request.getIsActive()) {
            stayLifecycleService.cancelFutureForProperty(property, "Property was deactivated by an admin");
        }
        return toAdminDto(propertyRepo.save(property), false);
    }

    @PatchMapping("/properties/{id}/completion-deduction")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO updateCompletionDeduction(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCompletionDeductionRequest request) {
        Property property = propertyRepo.findById(id)
                .orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        if (request.getCompletionGigCoinsDeduction() != null) property.setCompletionGigCoinsDeduction(request.getCompletionGigCoinsDeduction());
        if (request.getCompletionFeePercent() != null) property.setCompletionFeePercent(request.getCompletionFeePercent());
        property.setUpdatedAt(ManilaTime.now());
        adminAuditService.record("SET_PROPERTY_DEDUCTION", "PROPERTY", id,
                "deduction=" + request.getCompletionGigCoinsDeduction() + " percent=" + request.getCompletionFeePercent());
        return toAdminDto(propertyRepo.save(property), false);
    }

    @GetMapping("/stays")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public Page<AdminStayDTO> stays(@RequestParam(required = false) StayStatus status,
                                    @RequestParam(required = false) Long propertyId,
                                    @RequestParam(defaultValue = "false") boolean check,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                    @RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50),
                Sort.by(Sort.Order.desc("checkIn"), Sort.Order.desc("id")));
        if (check) return stayRepo.findByFlaggedAtIsNotNull(pageable.withSort(Sort.by("flaggedAt"))).map(AdminPropertyController::toAdminStayDto);
        return stayRepo.adminSearch(status, propertyId, from, to, q == null ? "" : q.trim(), pageable)
                .map(AdminPropertyController::toAdminStayDto);
    }

    @PostMapping("/stays/{id}/settle")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminStayDTO settleStay(@PathVariable Long id, @RequestParam StayLifecycleService.Settle answer) {
        stayLifecycleService.settle(id, answer);
        adminAuditService.record("SETTLE_STAY", "STAY", id, answer.name());
        return toAdminStayDto(stayRepo.findById(id).orElseThrow());
    }

    private AdminCatalogPartnerDTO toAdminDto(Property p, boolean includeRooms) {
        List<RoomType> rooms = roomTypeRepo.findByPropertyIdOrderByIdAsc(p.getId());
        List<AdminCatalogItemDTO> items = includeRooms
                ? rooms.stream().map(this::toItem).toList()
                : List.of();
        User owner = p.getOwner();
        return AdminCatalogPartnerDTO.builder()
                .id(p.getId())
                .ownerId(owner.getId())
                .ownerName(fullName(owner))
                .ownerEmail(owner.getEmail())
                .name(p.getName())
                .categories(List.of(p.getType().name()))
                .barangay(p.getBarangay())
                .city(p.getCity())
                .isVerified(p.getIsVerified())
                .isActive(p.getIsActive())
                .isAvailable(p.getIsActive())
                .catalogItemCount(includeRooms ? (long) items.size() : (long) rooms.size())
                .createdAt(p.getCreatedAt())
                .catalogItems(items)
                .completionGigCoinsDeduction(p.getCompletionGigCoinsDeduction())
                .completionFeePercent(p.getCompletionFeePercent())
                .ownerCancellationCount(p.getOwnerCancellationCount())
                .gigCoinsBalance(owner.getGigCoins() != null ? owner.getGigCoins() : 0)
                .build();
    }

    private AdminCatalogItemDTO toItem(RoomType room) {
        return AdminCatalogItemDTO.builder()
                .id(room.getId())
                .name(room.getName())
                .description(room.getDescription())
                .image(room.getPhotos() == null || room.getPhotos().isEmpty() ? null : room.getPhotos().get(0))
                .price(room.getPricePerNight())
                .available(room.getIsActive())
                .build();
    }

    private static AdminStayDTO toAdminStayDto(StayBooking b) {
        Property p = b.getProperty();
        User guest = b.getGuest();
        return AdminStayDTO.builder()
                .id(b.getId())
                .status(b.getStatus())
                .propertyId(p.getId())
                .propertyName(p.getName())
                .ownerId(p.getOwner().getId())
                .ownerName(fullName(p.getOwner()))
                .guestId(guest.getId())
                .guestName(fullName(guest))
                .roomTypeName(b.getRoomType().getName())
                .quantity(b.getQuantity())
                .checkIn(b.getCheckIn())
                .checkOut(b.getCheckOut())
                .totalPrice(b.getTotalPrice())
                .paymentMethod(b.getPaymentMethod())
                .downpaymentAmount(b.getDownpaymentAmount())
                .paymentReference(b.getPaymentReference())
                .paymentProofUrl(b.getPaymentProofUrl())
                .firstPaymentReference(b.getFirstPaymentReference())
                .firstPaymentProofUrl(b.getFirstPaymentProofUrl())
                .paymentConfirmedAt(b.getPaymentConfirmedAt())
                .downpaymentRefund(b.getDownpaymentRefund())
                .ownerGcashName(p.getOwner().getGcashAccountName())
                .cancelReason(b.getCancelReason())
                .cancelledBy(com.wegotcha.backend.mapper.StayMapper.cancelledBy(b))
                .cancelledByOwner(b.getCancelledBy() != null && b.getCancelledBy().getId().equals(p.getOwner().getId()))
                .createdAt(b.getCreatedAt())
                .flagReason(b.getFlaggedAt() == null ? null : b.getFlagReason())
                .flaggedAt(b.getFlaggedAt())
                .build();
    }

    private static String fullName(User user) {
        return ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
    }
}
