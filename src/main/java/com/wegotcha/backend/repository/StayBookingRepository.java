package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.StayBooking;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface StayBookingRepository extends JpaRepository<StayBooking, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM StayBooking b WHERE b.id = :id")
    java.util.Optional<StayBooking> findByIdForUpdate(@Param("id") Long id);

    /** Stays still holding rooms for this guest or this property owner. Blocks account deletion. */
    @Query("SELECT COUNT(b) > 0 FROM StayBooking b WHERE (b.guest.id = :userId OR b.property.owner.id = :userId) " +
            "AND b.status IN :statuses")
    boolean existsActiveForUser(@Param("userId") Long userId,
                                @Param("statuses") java.util.Collection<com.wegotcha.backend.domain.StayStatus> statuses);

    @Query("SELECT b.id FROM StayBooking b WHERE b.status = com.wegotcha.backend.domain.StayStatus.CHECKED_IN AND b.flaggedAt IS NULL " +
            "AND b.checkOut <= :cutoff")
    List<Long> findDueForAutoCompleteIds(@Param("cutoff") LocalDate cutoff);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM StayBooking b WHERE b.property.id = :propertyId " +
            "AND b.status IN (com.wegotcha.backend.domain.StayStatus.PENDING, com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT, com.wegotcha.backend.domain.StayStatus.CONFIRMED) " +
            "AND b.checkIn >= :today")
    List<StayBooking> findFutureConfirmedByPropertyId(@Param("propertyId") Long propertyId, @Param("today") LocalDate today);

    /** PENDING requests older than {@code createdBefore}, or for today and older than {@code sameDayBefore}, or for a day that passed. */
    @Query("SELECT b.id FROM StayBooking b WHERE b.status = com.wegotcha.backend.domain.StayStatus.PENDING " +
            "AND (b.createdAt < :createdBefore OR b.checkIn < :today OR (b.checkIn = :today AND b.createdAt < :sameDayBefore))")
    List<Long> findExpiredPendingIds(@Param("createdBefore") java.time.LocalDateTime createdBefore,
                                     @Param("sameDayBefore") java.time.LocalDateTime sameDayBefore,
                                     @Param("today") LocalDate today);

    /** Downpayments not sent by the deadline, or sent but still not answered by the host after check-in day. */
    @Query("SELECT b.id FROM StayBooking b WHERE b.status = com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT " +
            "AND ((b.paymentSubmittedAt IS NULL AND b.paymentDeadline < :now) OR (b.paymentSubmittedAt IS NOT NULL AND b.checkIn < :today))")
    List<Long> findUnpaidDueIds(@Param("now") java.time.LocalDateTime now, @Param("today") LocalDate today);

    // Nights are [checkIn, checkOut): checkOut is exclusive, so back-to-back stays do not overlap.
    // PENDING holds rooms too, so a second guest cannot request the last unit.
    @Query("SELECT b FROM StayBooking b WHERE b.roomType.id = :roomTypeId " +
            "AND b.status IN (com.wegotcha.backend.domain.StayStatus.PENDING, com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT, com.wegotcha.backend.domain.StayStatus.CONFIRMED, com.wegotcha.backend.domain.StayStatus.CHECKED_IN) " +
            "AND b.checkIn < :checkOut AND b.checkOut > :checkIn")
    List<StayBooking> findHolding(@Param("roomTypeId") Long roomTypeId,
                                  @Param("checkIn") LocalDate checkIn,
                                  @Param("checkOut") LocalDate checkOut);

    @Query("SELECT b FROM StayBooking b WHERE b.status = com.wegotcha.backend.domain.StayStatus.CONFIRMED AND b.checkIn = :day")
    List<StayBooking> findArriving(@Param("day") LocalDate day);

    boolean existsByPropertyId(Long propertyId);

    @Query("SELECT COUNT(b) > 0 FROM StayBooking b WHERE b.flaggedAt IS NOT NULL AND (b.guest.id = :userId OR b.property.owner.id = :userId)")
    boolean existsFlaggedForUser(@Param("userId") Long userId);

    long countByFlaggedAtIsNotNull();
    org.springframework.data.domain.Page<StayBooking> findByFlaggedAtIsNotNull(org.springframework.data.domain.Pageable pageable);
    long countByGuestIdAndStatus(Long guestId, com.wegotcha.backend.domain.StayStatus status);

    @Query("SELECT b.id FROM StayBooking b WHERE (b.guest.id = :userId OR b.property.owner.id = :userId) " +
            "AND b.status IN (com.wegotcha.backend.domain.StayStatus.PENDING, com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT, com.wegotcha.backend.domain.StayStatus.CONFIRMED, com.wegotcha.backend.domain.StayStatus.CHECKED_IN) ORDER BY b.id")
    List<Long> findOpenIdsForUser(@Param("userId") Long userId);

    /** Check-out passed and the guest's code was never used: the host is asked if they came. */
    @Query("SELECT b.id FROM StayBooking b WHERE b.status = com.wegotcha.backend.domain.StayStatus.CONFIRMED AND b.flaggedAt IS NULL " +
            "AND b.checkOut < :today AND (b.checkInAskedAt IS NULL OR b.checkInAskedAt <= :askedBefore)")
    List<Long> findToAskHostIds(@Param("today") LocalDate today, @Param("askedBefore") java.time.LocalDateTime askedBefore);

    @Query("SELECT COUNT(b) FROM StayBooking b WHERE b.property.owner.id = :ownerId AND b.saidNoGuestAt > :since")
    long countSaidNoGuest(@Param("ownerId") Long ownerId, @Param("since") java.time.LocalDateTime since);

    @Query("SELECT COUNT(b) FROM StayBooking b WHERE b.guest.id = :guestId AND b.status = com.wegotcha.backend.domain.StayStatus.NO_SHOW AND b.saidNoGuestAt > :since")
    long countGuestNoShows(@Param("guestId") Long guestId, @Param("since") java.time.LocalDateTime since);

    @Query("SELECT COUNT(b) FROM StayBooking b WHERE b.property.owner.id = :ownerId AND b.hostCancelledAt > :since")
    long countHostCancelled(@Param("ownerId") Long ownerId, @Param("since") java.time.LocalDateTime since);

    /** {total price, property fee percent} of the owner's stays that will still be charged on completion. */
    @Query("SELECT b.totalPrice, b.property.completionFeePercent FROM StayBooking b WHERE b.property.owner.id = :ownerId " +
            "AND b.status IN (com.wegotcha.backend.domain.StayStatus.PENDING, com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT, com.wegotcha.backend.domain.StayStatus.CONFIRMED, com.wegotcha.backend.domain.StayStatus.CHECKED_IN)")
    List<Object[]> findOpenFeeBasesByOwner(@Param("ownerId") Long ownerId);

    boolean existsByRoomTypeId(Long roomTypeId);

    List<StayBooking> findByPropertyIdOrderByCheckInDesc(Long propertyId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"guest", "property", "property.owner", "roomType"})
    List<StayBooking> findByPropertyIdOrderByCheckInAsc(Long propertyId);

    List<StayBooking> findByGuestIdOrderByCheckInDesc(Long guestId);

    List<StayBooking> findByGuestIdOrderByCheckInDesc(Long guestId, org.springframework.data.domain.Pageable pageable);

    List<StayBooking> findByPropertyOwnerIdOrderByCheckInDesc(Long ownerId, org.springframework.data.domain.Pageable pageable);

    List<StayBooking> findByPropertyOwnerIdOrderByCheckInAsc(Long ownerId);

    @Query("SELECT b.status, COUNT(b) FROM StayBooking b GROUP BY b.status")
    List<Object[]> countGroupedByStatus();

    @Query("SELECT b FROM StayBooking b JOIN b.property p JOIN p.owner o JOIN b.guest g WHERE " +
            "(:status IS NULL OR b.status = :status) " +
            "AND (:propertyId IS NULL OR p.id = :propertyId) " +
            "AND (:from IS NULL OR b.checkIn >= :from) " +
            "AND (:to IS NULL OR b.checkIn <= :to) " +
            "AND (:q = '' OR LOCATE(LOWER(:q), LOWER(p.name)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(CONCAT(COALESCE(g.firstName, ''), ' ', COALESCE(g.lastName, '')))) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(g.email)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(CONCAT(COALESCE(o.firstName, ''), ' ', COALESCE(o.lastName, '')))) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(o.email)) > 0)")
    org.springframework.data.domain.Page<StayBooking> adminSearch(
            @Param("status") com.wegotcha.backend.domain.StayStatus status,
            @Param("propertyId") Long propertyId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("q") String q,
            org.springframework.data.domain.Pageable pageable);

    // "Future" = still holding rooms (PENDING/CONFIRMED/CHECKED_IN) and not yet checked out.
    @Query("SELECT COUNT(b) > 0 FROM StayBooking b WHERE b.property.id = :propertyId " +
            "AND b.status IN (com.wegotcha.backend.domain.StayStatus.PENDING, com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT, com.wegotcha.backend.domain.StayStatus.CONFIRMED, com.wegotcha.backend.domain.StayStatus.CHECKED_IN) " +
            "AND b.checkOut > :today")
    boolean existsFutureByPropertyId(@Param("propertyId") Long propertyId, @Param("today") LocalDate today);

    @Query("SELECT COUNT(b) > 0 FROM StayBooking b WHERE b.roomType.id = :roomTypeId " +
            "AND b.status IN (com.wegotcha.backend.domain.StayStatus.PENDING, com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT, com.wegotcha.backend.domain.StayStatus.CONFIRMED, com.wegotcha.backend.domain.StayStatus.CHECKED_IN) " +
            "AND b.checkOut > :today")
    boolean existsFutureByRoomTypeId(@Param("roomTypeId") Long roomTypeId, @Param("today") LocalDate today);
}
