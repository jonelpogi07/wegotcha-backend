package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.PropertyMapper;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.StayAvailabilityService;
import com.wegotcha.backend.service.StayBookingService;
import com.wegotcha.backend.service.StayDownpayment;
import com.wegotcha.backend.service.SystemSettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/v1/properties")
@RequiredArgsConstructor
public class PropertyController {
    // shortcut: capacity checks look 3 years ahead (assumed booking window), widen if bookings can be made further out.
    private static final int HORIZON_YEARS = 3;

    private final PropertyRepository propertyRepo;
    private final RoomTypeRepository roomRepo;
    private final RoomBlockRepository blockRepo;
    private final StayBookingRepository bookingRepo;
    private final StayAvailabilityService availability;
    private final CurrentUser currentUser;
    private final SystemSettingsService systemSettingsService;
    private final com.wegotcha.backend.service.BlockService blockService;
    private final com.wegotcha.backend.service.BusinessStaffService staff;
    private final org.springframework.context.ApplicationEventPublisher publisher;

    @GetMapping
    @Transactional(readOnly = true)
    public Page<PropertyDTO> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) PropertyType type,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String barangay,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
            @RequestParam(required = false) Integer guests,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean saved) {
        requireEnabled();
        boolean dated = hasStayDates(checkIn, checkOut);
        User viewer = currentUser.getOrNull();
        Long savedBy = com.wegotcha.backend.service.FavoriteService.savedBy(saved, viewer);
        java.util.Collection<Long> hidden = blockService.hiddenOwnerIds(viewer);
        Sort order = com.wegotcha.backend.common.NearSort.byHome(viewer, "p.lat", "p.lng", Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id")));
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), order);
        if (!dated && guests == null) {
            return propertyRepo.search(clean(q), type, clean(city), clean(barangay), hidden, savedBy, pageable)
                    .map(p -> publicDto(p, null, null, false, viewer));
        }
        // shortcut: availability is filtered in memory over at most 200 candidates (nearest first, or by name), so later matches
        // can be missed; move it into SQL if listings reach the hundreds.
        List<PropertyDTO> hits = propertyRepo.search(clean(q), type, clean(city), clean(barangay), hidden, savedBy,
                        PageRequest.of(0, 200, order))
                .stream()
                .map(p -> publicDto(p, dated ? checkIn : null, dated ? checkOut : null, false, viewer))
                .filter(d -> d.getRooms().stream().anyMatch(r -> (guests == null || r.getMaxGuests() >= guests)
                        && (!dated || r.getFreeUnits() >= 1)))
                .toList();
        int from = (int) Math.min(pageable.getOffset(), hits.size());
        return new PageImpl<>(hits.subList(from, Math.min(from + pageable.getPageSize(), hits.size())), pageable, hits.size());
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public PropertyDTO get(@PathVariable Long id,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut) {
        Property property = propertyRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        User viewer = currentUser.getOrNull();
        boolean canManage = canManage(viewer, property);
        if ((!systemSettingsService.isPropertiesEnabled() || !Boolean.TRUE.equals(property.getIsVerified())
                || !Boolean.TRUE.equals(property.getIsActive()) || property.getOwner().getRole() == Role.ADMIN
                || CurrentUser.suspended(property.getOwner())) && !canManage) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        blockService.hideIfBlocked(viewer, property.getOwner().getId());
        boolean dated = hasStayDates(checkIn, checkOut);
        return publicDto(property, dated ? checkIn : null, dated ? checkOut : null, true, viewer);
    }

    @GetMapping("/mine")
    @Transactional(readOnly = true)
    public List<PropertyDTO> mine() {
        Long ownerId = currentUser.requireNonAdmin().getId();
        return propertyRepo.findByOwnerIdOrderByIdDesc(ownerId).stream().map(this::toDto).toList();
    }

    @PostMapping
    @Transactional
    public PropertyDTO create(@Valid @RequestBody CreatePropertyRequest request) {
        User owner = currentUser.requireNonAdmin();
        CurrentUser.requireIdVerified(owner);
        validate(request);
        Property property = Property.builder().owner(owner).build();
        apply(property, request);
        return toDto(propertyRepo.save(property));
    }

    @PutMapping("/{id}")
    @Transactional
    public PropertyDTO update(@PathVariable Long id, @Valid @RequestBody UpdatePropertyRequest request) {
        Property property = getOwnedProperty(id);
        validate(request);
        if (Boolean.FALSE.equals(request.getIsActive())) {
            requireNoFutureBookings(bookingRepo.existsFutureByPropertyId(id, ManilaTime.today()));
        }
        var before = place(property);
        apply(property, request);
        if (Boolean.TRUE.equals(property.getIsVerified())) before.tellAdminsOfChange(place(property), publisher, property.getOwner().getId(), "property", "properties", id);
        if (request.getIsActive() != null) {
            // Reactivation by the owner goes back to admin review, so it cannot undo an admin suspension.
            if (Boolean.TRUE.equals(request.getIsActive()) && !Boolean.TRUE.equals(property.getIsActive())) {
                property.setIsVerified(false);
            }
            property.setIsActive(request.getIsActive());
        }
        return toDto(propertyRepo.save(property));
    }

    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        Property property = getOwnedProperty(id);
        requireNoFutureBookings(bookingRepo.existsFutureByPropertyId(id, ManilaTime.today()));
        staff.forget(BusinessKind.PROPERTY, id);
        if (bookingRepo.existsByPropertyId(id)) { // FKs cascade, so a hard delete would erase booking history
            property.setIsActive(false);
            property.setUpdatedAt(ManilaTime.now());
            propertyRepo.save(property);
        } else {
            propertyRepo.delete(property);
        }
    }

    @PostMapping("/{id}/rooms")
    @Transactional
    public RoomTypeDTO addRoom(@PathVariable Long id, @Valid @RequestBody RoomTypeRequest request) {
        Property property = getOwnedProperty(id);
        validate(request);
        RoomType room = RoomType.builder().property(property).build();
        applyRoom(room, request);
        room.setIsActive(request.getIsActive() == null || request.getIsActive());
        return PropertyMapper.toRoomDto(roomRepo.save(room), null);
    }

    @PutMapping("/{id}/rooms/{roomId}")
    @Transactional
    public RoomTypeDTO updateRoom(@PathVariable Long id, @PathVariable Long roomId,
                                  @Valid @RequestBody RoomTypeRequest request) {
        RoomType room = getOwnedRoomForUpdate(id, roomId);
        validate(request);
        LocalDate today = ManilaTime.today();
        if (Boolean.FALSE.equals(request.getIsActive())) {
            requireNoFutureBookings(bookingRepo.existsFutureByRoomTypeId(roomId, today));
        }
        if (request.getUnitCount() < room.getUnitCount()
                && availability.maxHeld(room, today, today.plusYears(HORIZON_YEARS)) > request.getUnitCount()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Fewer units than already booked or blocked on a future night");
        }
        applyRoom(room, request);
        if (request.getIsActive() != null) room.setIsActive(request.getIsActive());
        return PropertyMapper.toRoomDto(roomRepo.save(room), null);
    }

    @DeleteMapping("/{id}/rooms/{roomId}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRoom(@PathVariable Long id, @PathVariable Long roomId) {
        RoomType room = getOwnedRoomForUpdate(id, roomId);
        requireNoFutureBookings(bookingRepo.existsFutureByRoomTypeId(roomId, ManilaTime.today()));
        if (bookingRepo.existsByRoomTypeId(roomId)) { // keep booking history
            room.setIsActive(false);
            roomRepo.save(room);
        } else {
            roomRepo.delete(room);
        }
    }

    @GetMapping("/{id}/rooms/{roomId}/blocks")
    @Transactional(readOnly = true)
    public List<RoomBlockDTO> blocks(@PathVariable Long id, @PathVariable Long roomId) {
        getWorkedRoom(id, roomId);
        return blockRepo.findByRoomTypeIdOrderByStartDateAsc(roomId).stream().map(PropertyMapper::toBlockDto).toList();
    }

    @PostMapping("/{id}/rooms/{roomId}/blocks")
    @Transactional
    public RoomBlockDTO createBlock(@PathVariable Long id, @PathVariable Long roomId,
                                    @Valid @RequestBody RoomBlockRequest request) {
        RoomType room = roomRepo.findByIdForUpdate(roomId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        getWorkedRoom(id, roomId);
        if (!request.getStartDate().isBefore(request.getEndDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "startDate must be before endDate");
        }
        LocalDate from = request.getStartDate().isBefore(ManilaTime.today()) ? ManilaTime.today() : request.getStartDate();
        // Only future nights matter: a block entirely in the past holds nothing.
        if (from.isBefore(request.getEndDate())
                && availability.maxHeld(room, from, request.getEndDate()) + request.getUnits() > room.getUnitCount()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Not enough free units to block on those nights");
        }
        logStaff(room.getProperty(), "Blocked " + room.getName() + ", " + request.getStartDate() + " to " + request.getEndDate());
        return PropertyMapper.toBlockDto(blockRepo.save(RoomBlock.builder().roomType(room)
                .startDate(request.getStartDate()).endDate(request.getEndDate())
                .units(request.getUnits()).note(request.getNote()).build()));
    }

    @DeleteMapping("/{id}/rooms/{roomId}/blocks/{blockId}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBlock(@PathVariable Long id, @PathVariable Long roomId, @PathVariable Long blockId) {
        RoomType room = getWorkedRoom(id, roomId);
        RoomBlock block = blockRepo.findById(blockId)
                .filter(k -> k.getRoomType().getId().equals(roomId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        logStaff(room.getProperty(), "Unblocked " + room.getName() + ", " + block.getStartDate() + " to " + block.getEndDate());
        blockRepo.delete(block);
    }

    @GetMapping("/{id}/bookings")
    @Transactional(readOnly = true)
    public List<PropertyBookingDTO> bookings(@PathVariable Long id, @RequestParam(required = false) StayStatus status) {
        getOwnedProperty(id);
        return bookingRepo.findByPropertyIdOrderByCheckInDesc(id).stream()
                .filter(b -> status == null || b.getStatus() == status)
                .map(PropertyMapper::toBookingDto).toList();
    }

    private static boolean canManage(User viewer, Property p) {
        return viewer != null && (viewer.getRole() == Role.ADMIN || viewer.getId().equals(p.getOwner().getId()));
    }

    /** The exact place is for the owner and admins; a guest gets it with the accepted booking. Active rooms only; freeUnits per room when dates are given (already validated). */
    private PropertyDTO publicDto(Property p, LocalDate checkIn, LocalDate checkOut, boolean withCalendar, User viewer) {
        LocalDate today = ManilaTime.today();
        LocalDate end = today.plusDays(StayBookingService.MAX_ADVANCE_DAYS + StayBookingService.MAX_NIGHTS);
        List<RoomType> rooms = roomRepo.findByPropertyIdOrderByIdAsc(p.getId()).stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsActive())).toList();
        boolean exact = canManage(viewer, p);
        return PropertyMapper.toDto(p, rooms).toBuilder()
                .lat(exact ? p.getLat() : GeoUtil.blur(p.getLat())).lng(exact ? p.getLng() : GeoUtil.blur(p.getLng()))
                .rooms(rooms.stream().map(r -> PropertyMapper.toRoomDto(r,
                        checkIn == null ? null : availability.freeUnits(r, checkIn, checkOut))
                        .toBuilder().bookedNights(withCalendar ? availability.bookedNights(r, today, end) : null).build()).toList())
                .build();
    }

    /** True when both dates are given and form a valid stay (400 otherwise); a lone date is ignored. */
    private static boolean hasStayDates(LocalDate checkIn, LocalDate checkOut) {
        if (checkIn == null || checkOut == null) return false;
        StayBookingService.requireValidStay(checkIn, checkOut);
        return true;
    }

    private void requireEnabled() {
        if (!systemSettingsService.isPropertiesEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Properties feature is disabled");
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private PropertyDTO toDto(Property p) {
        return PropertyMapper.toDto(p, roomRepo.findByPropertyIdOrderByIdAsc(p.getId()));
    }

    private Property getOwnedProperty(Long id) {
        Property property = propertyRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!property.getOwner().getId().equals(currentUser.requireNonAdmin().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can manage this property");
        }
        return property;
    }

    private void logStaff(Property p, String action) {
        staff.log(currentUser.requireNonAdmin(), BusinessKind.PROPERTY, p.getId(), p.getOwner(), action);
    }

    /** For blocking dates: the owner, or staff of this property. */
    private RoomType getWorkedRoom(Long id, Long roomId) {
        Property p = propertyRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (staff.actFor(currentUser.requireNonAdmin(), BusinessKind.PROPERTY, id, p.getOwner(), false) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can manage this property");
        }
        return roomRepo.findById(roomId)
                .filter(r -> r.getProperty().getId().equals(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Lock first so room state read afterwards is fresh, then check owner and membership on the locked entity. */
    private RoomType getOwnedRoomForUpdate(Long id, Long roomId) {
        RoomType room = roomRepo.findByIdForUpdate(roomId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        getOwnedProperty(id);
        if (!room.getProperty().getId().equals(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return room;
    }

    private static void requireNoFutureBookings(boolean hasFuture) {
        if (hasFuture) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "There are upcoming bookings; cancel them first");
        }
    }

    private static void validate(CreatePropertyRequest r) {
        GeoUtil.requireValidPin(r.getLat(), r.getLng(), false);
        UploadUrl.requireUploadUrl(r.getThumbnailImage(), false);
        if (r.getPhotos() != null) r.getPhotos().forEach(u -> UploadUrl.requireUploadUrl(u, false));
    }

    private static void validate(RoomTypeRequest r) {
        if (r.getPhotos() != null) r.getPhotos().forEach(u -> UploadUrl.requireUploadUrl(u, false));
    }

    private static com.wegotcha.backend.service.ListingPlace place(Property p) {
        return new com.wegotcha.backend.service.ListingPlace(p.getName(), p.getBarangay(), p.getCity(), p.getLat(), p.getLng());
    }

    private static void apply(Property p, CreatePropertyRequest r) {
        if (r.getLat() != null) { // omitted pin keeps the existing one
            p.setLat(r.getLat());
            p.setLng(r.getLng());
        }
        p.setName(r.getName().trim());
        p.setType(r.getType());
        p.setDescription(r.getDescription());
        p.setThumbnailImage(r.getThumbnailImage());
        p.setPhotos(r.getPhotos() == null ? new ArrayList<>() : new ArrayList<>(r.getPhotos()));
        p.setBarangay(r.getBarangay().trim());
        p.setCity(r.getCity().trim());
        p.setCheckInTime(r.getCheckInTime());
        p.setCheckOutTime(r.getCheckOutTime());
        if (r.getDownpaymentPercent() != null) { // older apps do not send it
            if (!StayDownpayment.PERCENTS.contains(r.getDownpaymentPercent())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose no downpayment, 20%, 30% or 50%");
            }
            if (r.getDownpaymentPercent() > 0 && !p.getOwner().hasGcash()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Add your GCash account first. Open Profile, then GCash account.");
            }
            p.setDownpaymentPercent(r.getDownpaymentPercent());
        }
        p.setUpdatedAt(ManilaTime.now());
    }

    private static void applyRoom(RoomType room, RoomTypeRequest r) {
        room.setName(r.getName().trim());
        room.setDescription(r.getDescription());
        room.setPhotos(r.getPhotos() == null ? new ArrayList<>() : new ArrayList<>(r.getPhotos()));
        room.setPricePerNight(r.getPricePerNight());
        room.setMaxGuests(r.getMaxGuests());
        room.setUnitCount(r.getUnitCount());
    }
}
