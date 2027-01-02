package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.Property;
import com.wegotcha.backend.domain.BusinessKind;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.StayBooking;
import com.wegotcha.backend.domain.StayStatus;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.CancelStayRequest;
import com.wegotcha.backend.dto.CreateStayRequest;
import com.wegotcha.backend.dto.StayCounterRequest;
import com.wegotcha.backend.dto.StayBookingDTO;
import com.wegotcha.backend.dto.SubmitPaymentRequest;
import com.wegotcha.backend.mapper.StayMapper;
import com.wegotcha.backend.repository.StayBookingRepository;
import com.wegotcha.backend.service.StayBookingService;
import com.wegotcha.backend.service.StayLifecycleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/stays")
@RequiredArgsConstructor
public class StayController {
    private final StayBookingService bookingService;
    private final StayLifecycleService lifecycleService;
    private final StayBookingRepository bookingRepo;
    private final CurrentUser currentUser;
    private final com.wegotcha.backend.service.BusinessStaffService staff;
    private final com.wegotcha.backend.repository.PropertyRepository propertyRepo;

    @PostMapping
    public StayBookingDTO book(@Valid @RequestBody CreateStayRequest request) {
        return bookingService.book(currentUser.requireNonAdmin(), request);
    }

    /** Guest by default; role=owner lists every stay across the user's properties, soonest check-in first. */
    @GetMapping("/mine")
    @Transactional(readOnly = true)
    public List<StayBookingDTO> mine(@RequestParam(defaultValue = "guest") String role,
                                     @RequestParam(required = false) StayStatus status) {
        User user = currentUser.requireNonAdmin();
        List<StayBooking> list = "owner".equalsIgnoreCase(role)
                ? bookingRepo.findByPropertyOwnerIdOrderByCheckInAsc(user.getId())
                : bookingRepo.findByGuestIdOrderByCheckInDesc(user.getId());
        return list.stream()
                .filter(b -> status == null || b.getStatus() == status)
                .map(b -> StayMapper.toDto(b, user)).toList();
    }

    /** One property's stays, for its owner or staff: open ones first by check-in, then finished ones, newest first. */
    @GetMapping("/property/{propertyId}")
    @Transactional(readOnly = true)
    public List<StayBookingDTO> forProperty(@PathVariable Long propertyId) {
        Property p = propertyRepo.findById(propertyId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        User owner = staff.actFor(currentUser.requireNonAdmin(), BusinessKind.PROPERTY, propertyId, p.getOwner(), false);
        if (owner == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not work at this property");
        List<StayBooking> open = new java.util.ArrayList<>(), done = new java.util.ArrayList<>();
        for (StayBooking b : bookingRepo.findByPropertyIdOrderByCheckInAsc(propertyId)) {
            (switch (b.getStatus()) {
                case PENDING, AWAITING_PAYMENT, CONFIRMED, CHECKED_IN -> open;
                default -> done;
            }).add(b);
        }
        java.util.Collections.reverse(done);
        open.addAll(done);
        return open.stream().map(b -> StayMapper.toDto(b, owner)).toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public StayBookingDTO get(@PathVariable Long id) {
        StayBooking booking = bookingRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        User viewer = currentUser.get();
        if (viewer.getRole() != Role.ADMIN && !viewer.getId().equals(booking.getGuest().getId())
                && staff.actFor(viewer, BusinessKind.PROPERTY, booking.getProperty().getId(), booking.getProperty().getOwner(), false) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return StayMapper.toDto(booking, viewer);
    }

    /** The same endpoint serves both sides: the guest cancels their booking, the owner cancels with a reason. */
    @PostMapping("/{id}/cancel")
    public StayBookingDTO cancel(@PathVariable Long id,
                                 @RequestBody(required = false) CancelStayRequest request) {
        User user = currentUser.requireNonAdmin();
        return StayMapper.toDto(lifecycleService.cancel(user, id, request == null ? null : request.getReason()), user);
    }

    /** The owner accepts a pending request. */
    @PostMapping("/{id}/confirm")
    public StayBookingDTO confirm(@PathVariable Long id) {
        lifecycleService.confirm(currentUser.requireNonAdmin(), id);
        return reloaded(id);
    }

    /** The owner turns down a pending request; a reason is required. */
    @PostMapping("/{id}/decline")
    public StayBookingDTO decline(@PathVariable Long id, @RequestBody CancelStayRequest request) {
        lifecycleService.decline(currentUser.requireNonAdmin(), id, request.getReason());
        return reloaded(id);
    }

    /** Either side sends a new total for this booking. Body: {totalPrice, note?, counterRound?}. */
    @PostMapping("/{id}/counter")
    public StayBookingDTO counter(@PathVariable Long id, @RequestBody StayCounterRequest request) {
        lifecycleService.counter(currentUser.requireNonAdmin(), id, request.getTotalPrice(), request.getNote(),
                request.getCounterRound());
        return reloaded(id);
    }

    /** The receiver of the pending counter accepts it; the stay is confirmed at that total. Body optional: {counterRound?}. */
    @PostMapping("/{id}/accept-counter")
    public StayBookingDTO acceptCounter(@PathVariable Long id, @RequestBody(required = false) StayCounterRequest request) {
        lifecycleService.acceptCounter(currentUser.requireNonAdmin(), id, request == null ? null : request.getCounterRound());
        return reloaded(id);
    }

    /** The guest says the downpayment was sent to the host's GCash. */
    @PostMapping("/{id}/downpayment")
    public StayBookingDTO submitDownpayment(@PathVariable Long id, @Valid @RequestBody SubmitPaymentRequest request) {
        lifecycleService.submitDownpayment(currentUser.requireNonAdmin(), id, request.getReferenceNumber(), request.getProofUrl());
        return reloaded(id);
    }

    @PostMapping("/{id}/downpayment/received")
    public StayBookingDTO downpaymentReceived(@PathVariable Long id) {
        lifecycleService.downpaymentReceived(currentUser.requireNonAdmin(), id);
        return reloaded(id);
    }

    @PostMapping("/{id}/downpayment/not-received")
    public StayBookingDTO downpaymentNotReceived(@PathVariable Long id) {
        lifecycleService.downpaymentNotReceived(currentUser.requireNonAdmin(), id);
        return reloaded(id);
    }

    private StayBookingDTO reloaded(Long id) {
        return StayMapper.toDto(bookingRepo.findById(id).orElseThrow(), currentUser.requireNonAdmin());
    }

    @PostMapping("/{id}/check-in")
    public StayBookingDTO checkIn(@PathVariable Long id) {
        throw com.wegotcha.backend.service.ArrivalCodeService.codeRequired(); // older apps only: use /arrival-codes
    }

    /** The guest arrived and nobody from the property was there. */
    @PostMapping("/{id}/host-no-show")
    public StayBookingDTO hostNoShow(@PathVariable Long id, @RequestBody(required = false) com.wegotcha.backend.dto.PinDTO at) {
        lifecycleService.hostNoShow(currentUser.requireNonAdmin(), id, at);
        return reloaded(id);
    }

    /** The host marked a no-show, but the guest says they came. */
    @PostMapping("/{id}/dispute-no-show")
    public StayBookingDTO disputeNoShow(@PathVariable Long id) {
        lifecycleService.disputeNoShow(currentUser.requireNonAdmin(), id);
        return reloaded(id);
    }

    /** The host's answer after a check-out without a used code. */
    @PostMapping("/{id}/guest-stayed")
    public StayBookingDTO guestStayed(@PathVariable Long id, @RequestParam boolean stayed) {
        lifecycleService.answerStayed(currentUser.requireNonAdmin(), id, stayed);
        return reloaded(id);
    }

    @PostMapping("/{id}/complete")
    public StayBookingDTO complete(@PathVariable Long id) {
        lifecycleService.complete(currentUser.requireNonAdmin(), id);
        return reloaded(id);
    }

    @PostMapping("/{id}/no-show")
    public StayBookingDTO noShow(@PathVariable Long id) {
        lifecycleService.noShow(currentUser.requireNonAdmin(), id);
        return reloaded(id);
    }
}
