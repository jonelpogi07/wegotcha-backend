package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MerchantOrderRepository extends JpaRepository<MerchantOrder, Long> {
    /** Orders whose next step is counted in minutes. A flagged payment waits for a person, not for the clock. */
    @Query("SELECT COUNT(o) > 0 FROM MerchantOrder o WHERE o.status IN ("
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_MERCHANT, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.SEARCHING_RIDER) "
            + "OR (o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_PAYMENT "
            + "AND (o.paymentSubmittedAt IS NULL OR o.flaggedAt IS NULL))")
    boolean hasOrderWithDeadline();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MerchantOrder o WHERE o.id = :id")
    Optional<MerchantOrder> findByIdForUpdate(@Param("id") Long id);

    /** Orders still in flight for this client or for this merchant owner. Blocks account deletion. */
    @Query("SELECT COUNT(o) > 0 FROM MerchantOrder o WHERE (o.client.id = :userId OR o.merchant.owner.id = :userId) "
            + "AND o.status IN :statuses")
    boolean existsActiveForUser(@Param("userId") Long userId,
                                @Param("statuses") Collection<MerchantOrderStatus> statuses);

    @Query("SELECT o.id FROM MerchantOrder o LEFT JOIN o.rider r LEFT JOIN r.user ru WHERE (o.client.id = :userId OR o.merchant.owner.id = :userId OR ru.id = :userId) "
            + "AND o.status NOT IN (com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED, com.wegotcha.backend.domain.MerchantOrderStatus.REJECTED_BY_MERCHANT, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.CANCELLED, com.wegotcha.backend.domain.MerchantOrderStatus.EXPIRED) ORDER BY o.id")
    List<Long> findOpenIdsForUser(@Param("userId") Long userId);

    boolean existsByMerchantId(Long merchantId);
    boolean existsByMerchantIdAndStatusIn(Long merchantId, Collection<MerchantOrderStatus> statuses);

    Page<MerchantOrder> findByClientIdOrderByCreatedAtDesc(Long clientId, Pageable p);
    Page<MerchantOrder> findByClientIdAndRiderIsNotNullOrderByCreatedAtDesc(Long clientId, Pageable p);
    Page<MerchantOrder> findByRiderUserIdOrderByCreatedAtDesc(Long riderUserId, Pageable p);

    Page<MerchantOrder> findByMerchantIdOrderByCreatedAtDesc(Long merchantId, Pageable p);
    Page<MerchantOrder> findByMerchantOwnerIdOrderByCreatedAtDesc(Long ownerId, Pageable p);

    long countByClientIdAndStatus(Long clientId, MerchantOrderStatus status);

    /** Row-locked: a payment submitted while we wait on the lock is re-evaluated by Postgres and drops out of the result. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<MerchantOrder> findByRiderIdAndStatusAndPaymentSubmittedAtIsNull(Long riderId, MerchantOrderStatus status);

    @Query("SELECT COALESCE(SUM(o.feeGigCoins), 0) FROM MerchantOrder o WHERE o.merchant.owner.id = :ownerId "
            + "AND o.status NOT IN (com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.REJECTED_BY_MERCHANT, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.CANCELLED, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.EXPIRED)")
    long sumOpenFeesByOwner(@Param("ownerId") Long ownerId);

    @Query("SELECT COUNT(o) FROM MerchantOrder o WHERE o.rider.id = :riderId AND o.status IN ("
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_PAYMENT, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PREPARING, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.READY_FOR_PICKUP, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PICKED_UP) AND o.riderDeliveredAt IS NULL")
    long countActiveForRider(@Param("riderId") Long riderId);

    /** Open jobs whose store pin falls in the box; the feed service narrows by real distance. */
    @Query("SELECT o FROM MerchantOrder o JOIN FETCH o.merchant m JOIN FETCH m.owner JOIN FETCH o.client "
            + "WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.SEARCHING_RIDER AND o.rider IS NULL "
            + "ORDER BY o.searchStartedAt ASC")
    List<MerchantOrder> findSearching();

    @Query("SELECT o FROM MerchantOrder o JOIN FETCH o.merchant WHERE o.rider.id = :riderId AND o.status IN :statuses "
            + "ORDER BY o.statusChangedAt DESC")
    List<MerchantOrder> findForRider(@Param("riderId") Long riderId, @Param("statuses") Collection<MerchantOrderStatus> statuses);

    /** Everything the progress bar needs, read outside a transaction. */
    @Query("SELECT o FROM MerchantOrder o JOIN FETCH o.merchant JOIN FETCH o.client LEFT JOIN FETCH o.rider r LEFT JOIN FETCH r.user WHERE o.id = :id")
    Optional<MerchantOrder> findForProgress(@Param("id") Long id);

    @Query("SELECT o FROM MerchantOrder o JOIN FETCH o.merchant JOIN FETCH o.client c LEFT JOIN FETCH o.rider r LEFT JOIN FETCH r.user u "
            + "WHERE (c.id = :userId OR u.id = :userId) AND o.status IN (com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_MERCHANT, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.SEARCHING_RIDER, com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_PAYMENT, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PREPARING, com.wegotcha.backend.domain.MerchantOrderStatus.READY_FOR_PICKUP, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PICKED_UP) ORDER BY o.updatedAt")
    List<MerchantOrder> findActiveForProgress(@Param("userId") Long userId);

    /** Atomic accept: only one caller can flip a still-open order; 0 rows means someone else won. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE MerchantOrder o SET o.rider = :rider, o.status = :next, o.resumeStatus = NULL, o.riderAcceptedAt = :now, "
            + "o.statusChangedAt = :now, o.paymentDeadline = :paymentDeadline "
            + "WHERE o.id = :id AND o.rider IS NULL "
            + "AND o.status = com.wegotcha.backend.domain.MerchantOrderStatus.SEARCHING_RIDER")
    int claim(@Param("id") Long id, @Param("rider") PartnerRider rider, @Param("next") MerchantOrderStatus next,
              @Param("paymentDeadline") LocalDateTime paymentDeadline, @Param("now") LocalDateTime now);



    /** Orders this rider is waiting with at the client's pin. */
    @Query("SELECT o FROM MerchantOrder o WHERE o.rider.id = :riderId AND o.waitStartedAt IS NOT NULL AND o.returnStartedAt IS NULL "
            + "AND o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PICKED_UP")
    List<MerchantOrder> findWaiting(@Param("riderId") Long riderId);

    /** Only the two times, so a delivery saved at the same moment is never overwritten. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE MerchantOrder o SET o.waitStartedAt = :started, o.waitSeenAt = :seen WHERE o.id = :id AND o.returnStartedAt IS NULL "
            + "AND o.waitStartedAt IS NOT NULL AND o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PICKED_UP")
    int updateWait(@Param("id") Long id, @Param("started") LocalDateTime started, @Param("seen") LocalDateTime seen);

    /** The last cash order that was lost because the client was not there: brought back by the rider, or closed by an admin for that reason. */
    @Query("SELECT MAX(COALESCE(o.returnedAt, o.statusChangedAt)) FROM MerchantOrder o WHERE o.client.id = :clientId "
            + "AND o.paymentMethod = com.wegotcha.backend.domain.RiderPaymentMethod.COD AND (o.returnedAt > :since "
            + "OR (o.returnedAt IS NULL AND o.status = com.wegotcha.backend.domain.MerchantOrderStatus.CANCELLED "
            + "AND o.flagReason = 'CLIENT_NOT_THERE' AND o.statusChangedAt > :since))")
    LocalDateTime lastCashReturn(@Param("clientId") Long clientId, @Param("since") LocalDateTime since);

    @Query("SELECT COUNT(o) FROM MerchantOrder o WHERE o.client.id = :clientId AND o.status = com.wegotcha.backend.domain.MerchantOrderStatus.CANCELLED "
            + "AND o.declineReason = :reason AND o.statusChangedAt > :since")
    long countCancelledFor(@Param("clientId") Long clientId, @Param("reason") String reason, @Param("since") LocalDateTime since);

    @Query("SELECT o.id FROM MerchantOrder o WHERE o.merchant.id = :merchantId AND o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_MERCHANT")
    List<Long> findUnansweredIds(@Param("merchantId") Long merchantId);

    /** Row-locked so a merchant answering at the same moment keeps their answer. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MerchantOrder o WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_MERCHANT AND o.merchantDeadline <= :now")
    List<MerchantOrder> findMerchantSilentForUpdate(@Param("now") LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MerchantOrder o WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.SEARCHING_RIDER AND o.rider IS NULL AND o.searchStartedAt <= :cutoff")
    List<MerchantOrder> findNoRiderForUpdate(@Param("cutoff") LocalDateTime cutoff);

    /** Row-locked so a payment or cancel racing the sweep drops out of the result instead of being overwritten. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MerchantOrder o WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_PAYMENT AND o.paymentSubmittedAt IS NULL "
            + "AND o.paymentDeadline <= :now")
    List<MerchantOrder> findUnpaidPastDeadlineForUpdate(@Param("now") LocalDateTime now);

    @Query("SELECT o FROM MerchantOrder o WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_PAYMENT AND o.paymentSubmittedAt IS NULL "
            + "AND o.paymentDeadline > :now AND o.paymentDeadline <= :until")
    List<MerchantOrder> findUnpaidDueBetween(@Param("now") LocalDateTime now, @Param("until") LocalDateTime until);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MerchantOrder o WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.SEARCHING_RIDER AND o.rider IS NULL "
            + "AND o.ringWidenedAt IS NULL AND o.searchStartedAt <= :cutoff")
    List<MerchantOrder> findRingDueForUpdate(@Param("cutoff") LocalDateTime cutoff);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE MerchantOrder o SET o.flaggedAt = :now, o.flagReason = :reason, o.updatedAt = :now "
            + "WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.PENDING_PAYMENT AND o.paymentSubmittedAt IS NOT NULL "
            + "AND o.paymentSubmittedAt <= :cutoff AND o.flaggedAt IS NULL")
    int flagUnconfirmed(@Param("cutoff") LocalDateTime cutoff, @Param("now") LocalDateTime now, @Param("reason") String reason);

    /** Paid (or COD) and in flight, but nothing has moved for too long. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE MerchantOrder o SET o.flaggedAt = :now, o.flagReason = :reason, o.updatedAt = :now "
            + "WHERE o.status IN (com.wegotcha.backend.domain.MerchantOrderStatus.PREPARING, com.wegotcha.backend.domain.MerchantOrderStatus.READY_FOR_PICKUP, com.wegotcha.backend.domain.MerchantOrderStatus.PICKED_UP) "
            + "AND o.riderDeliveredAt IS NULL AND o.statusChangedAt <= :cutoff "
            + "AND (o.flagReason IS NULL OR o.flagReason NOT IN (:reason, 'CLIENT_NOT_RECEIVED', 'CLIENT_NOT_THERE', 'STORE_NOT_THERE', 'RIDER_NOT_THERE'))")
    int flagStale(@Param("cutoff") LocalDateTime cutoff, @Param("now") LocalDateTime now, @Param("reason") String reason);

    /** Orders one sweep has just flagged, so admins can be told. */
    List<MerchantOrder> findByFlagReasonAndFlaggedAt(String flagReason, LocalDateTime flaggedAt);

    List<MerchantOrder> findTop100ByFlaggedAtIsNotNullOrderByFlaggedAtDesc();

    /**
     * Delivered-fee queue: a GCash order the rider has or had in hand, with the fee still unpaid.
     * Reported rows first, then the oldest.
     */
    @Query("SELECT o FROM MerchantOrder o JOIN FETCH o.merchant JOIN FETCH o.rider r JOIN FETCH r.user "
            + "WHERE o.paymentMethod = com.wegotcha.backend.domain.RiderPaymentMethod.ONLINE_PAYMENT "
            + "AND o.riderFeePaidAt IS NULL "
            + "AND o.status IN (com.wegotcha.backend.domain.MerchantOrderStatus.READY_FOR_PICKUP, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PICKED_UP, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED) "
            + "ORDER BY CASE WHEN o.riderFeeReportedAt IS NULL THEN 1 ELSE 0 END, o.statusChangedAt ASC")
    List<MerchantOrder> findUnpaidRiderFees();

    String TO_CHECK = "(o.flaggedAt IS NOT NULL OR ("
            + "o.paymentMethod = com.wegotcha.backend.domain.RiderPaymentMethod.ONLINE_PAYMENT "
            + "AND o.riderFeePaidAt IS NULL "
            + "AND (o.riderFeeReportedAt IS NOT NULL OR o.riderFeeUnpaidFlaggedAt IS NOT NULL) "
            + "AND o.status IN (com.wegotcha.backend.domain.MerchantOrderStatus.READY_FOR_PICKUP, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.PICKED_UP, "
            + "com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED)))";

    /** Orders an admin must look at: flagged, or a rider's delivery fee that is reported or late. Each order once. */
    @Query("SELECT COUNT(o) FROM MerchantOrder o WHERE " + TO_CHECK)
    long countToCheck();

    /** Same, for the client, store owner or rider. LEFT JOIN: an order without a rider counts too. */
    @Query("SELECT COUNT(o) > 0 FROM MerchantOrder o LEFT JOIN o.rider r LEFT JOIN r.user ru "
            + "WHERE (o.client.id = :userId OR o.merchant.owner.id = :userId OR ru.id = :userId) AND " + TO_CHECK)
    boolean existsToCheckForUser(@Param("userId") Long userId);

    @Query("SELECT COUNT(o) > 0 FROM MerchantOrder o WHERE o.rider.user.id = :userId AND o.status IN :statuses")
    boolean existsForRiderUser(@Param("userId") Long userId, @Param("statuses") Collection<MerchantOrderStatus> statuses);

    String ADMIN_WHERE = "WHERE o.status IN :statuses AND o.createdAt >= :from AND o.createdAt < :toExclusive "
            + "AND (:q = '%%' OR o.id = :id OR LOWER(m.name) LIKE :q ESCAPE '!' "
            + "OR LOWER(CONCAT(COALESCE(c.firstName, ''), ' ', COALESCE(c.lastName, ''))) LIKE :q ESCAPE '!')";

    @Query(value = "SELECT o FROM MerchantOrder o JOIN FETCH o.merchant m JOIN FETCH o.client c " + ADMIN_WHERE
            + " ORDER BY o.createdAt DESC, o.id DESC",
            countQuery = "SELECT COUNT(o) FROM MerchantOrder o JOIN o.merchant m JOIN o.client c " + ADMIN_WHERE)
    Page<MerchantOrder> findForAdmin(@Param("statuses") Collection<MerchantOrderStatus> statuses,
                                     @Param("from") LocalDateTime from, @Param("toExclusive") LocalDateTime toExclusive,
                                     @Param("q") String q, @Param("id") Long id, Pageable p);

    /** Every filter is optional. {@code search} is an order number, or part of a store or customer name. */
    default Page<MerchantOrder> adminSearch(String search, MerchantOrderStatus status, LocalDateTime from,
                                            LocalDateTime toExclusive, Pageable p) {
        String q = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        String number = q.startsWith("#") ? q.substring(1) : q;
        return findForAdmin(status == null ? java.util.EnumSet.allOf(MerchantOrderStatus.class) : List.of(status),
                from == null ? LocalDateTime.of(2000, 1, 1, 0, 0) : from,
                toExclusive == null ? LocalDateTime.of(2999, 1, 1, 0, 0) : toExclusive,
                "%" + q.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%",
                number.matches("\\d{1,18}") ? Long.valueOf(number) : -1L, p);
    }

    /** READY_FOR_PICKUP for too long with the fee unpaid and not yet queued. Row-locked, so a store tap wins. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MerchantOrder o WHERE o.status = com.wegotcha.backend.domain.MerchantOrderStatus.READY_FOR_PICKUP "
            + "AND o.paymentMethod = com.wegotcha.backend.domain.RiderPaymentMethod.ONLINE_PAYMENT "
            + "AND o.riderFeePaidAt IS NULL AND o.riderFeeUnpaidFlaggedAt IS NULL AND o.statusChangedAt <= :cutoff")
    List<MerchantOrder> findRiderFeeDueForUpdate(@Param("cutoff") LocalDateTime cutoff);

    String HISTORY_WHERE = "WHERE o.rider.id = :riderId AND o.status IN :statuses "
            + "AND (:anyPayment = true OR o.paymentMethod = :payment) "
            + "AND COALESCE(o.deliveredAt, o.statusChangedAt) >= :from AND COALESCE(o.deliveredAt, o.statusChangedAt) < :toExclusive "
            + "AND (LOWER(m.name) LIKE :q OR LOWER(o.dropoffLabel) LIKE :q OR LOWER(o.barangay) LIKE :q OR LOWER(o.city) LIKE :q)";

    /** A rider's finished orders in [from, toExclusive). q is a lower-cased LIKE pattern. */
    @Query(value = "SELECT o FROM MerchantOrder o JOIN FETCH o.merchant m " + HISTORY_WHERE,
            countQuery = "SELECT COUNT(o) FROM MerchantOrder o JOIN o.merchant m " + HISTORY_WHERE)
    Page<MerchantOrder> findRiderHistory(@Param("riderId") Long riderId, @Param("statuses") Collection<MerchantOrderStatus> statuses,
                                         @Param("anyPayment") boolean anyPayment, @Param("payment") RiderPaymentMethod payment,
                                         @Param("from") LocalDateTime from, @Param("toExclusive") LocalDateTime toExclusive,
                                         @Param("q") String q, Pageable p);

    interface RiderTotals { Number getEarnings(); Number getDelivered(); Number getKm(); Number getCancelled(); }

    @Query("SELECT COALESCE(SUM(CASE WHEN o.status = com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED THEN o.deliveryFee ELSE 0 END), 0) AS earnings, "
            + "COUNT(CASE WHEN o.status = com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED THEN 1 END) AS delivered, "
            + "COALESCE(SUM(CASE WHEN o.status = com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED THEN o.distanceKm ELSE 0.0 END), 0.0) AS km, "
            + "COUNT(CASE WHEN o.status <> com.wegotcha.backend.domain.MerchantOrderStatus.DELIVERED THEN 1 END) AS cancelled "
            + "FROM MerchantOrder o WHERE o.rider.id = :riderId AND o.status IN :statuses "
            + "AND (:anyPayment = true OR o.paymentMethod = :payment) "
            + "AND COALESCE(o.deliveredAt, o.statusChangedAt) >= :from AND COALESCE(o.deliveredAt, o.statusChangedAt) < :toExclusive")
    RiderTotals riderTotals(@Param("riderId") Long riderId, @Param("statuses") Collection<MerchantOrderStatus> statuses,
                            @Param("anyPayment") boolean anyPayment, @Param("payment") RiderPaymentMethod payment,
                            @Param("from") LocalDateTime from, @Param("toExclusive") LocalDateTime toExclusive);
}
