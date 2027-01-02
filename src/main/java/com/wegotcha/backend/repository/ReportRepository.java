package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Report;
import com.wegotcha.backend.domain.ReportStatus;
import com.wegotcha.backend.domain.ReportType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Collection;
import java.util.Optional;

public interface ReportRepository extends JpaRepository<Report, Long>, JpaSpecificationExecutor<Report> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Report r WHERE r.id = :reportId")
    Optional<Report> findByIdForUpdate(@Param("reportId") Long reportId);
    List<Report> findByJobId(Long jobId);
    boolean existsByIdAndReporterId(Long reportId, Long reporterId);
    boolean existsByJobIdAndStatus(Long jobId, ReportStatus status);
    @Query("SELECT r FROM Report r WHERE r.reporter.id = :userId OR r.targetUser.id = :userId")
    Page<Report> findPageForUser(@Param("userId") Long userId, Pageable pageable);
    List<Report> findByReporterIdOrTargetUserId(Long reporterId, Long targetUserId);
    boolean existsByTypeAndReporterIdAndChatThreadIdAndTargetUserIdAndStatusIn(
            ReportType type, Long reporterId, Long chatThreadId, Long targetUserId, Collection<ReportStatus> statuses);

    long countByStatus(ReportStatus status);

    String WAITING = "(r.status = com.wegotcha.backend.domain.ReportStatus.PENDING "
            + "OR (r.status = com.wegotcha.backend.domain.ReportStatus.APPEALED AND EXISTS (SELECT a.id FROM Appeal a "
            + "WHERE a.report = r AND a.status = com.wegotcha.backend.domain.AppealStatus.PENDING)))";
    String COMPLAINT = "(com.wegotcha.backend.domain.ReportType.USER_REPORT, com.wegotcha.backend.domain.ReportType.LISTING_REPORT)";

    /** Gig and chat reports nobody has decided yet, with their open appeals. Old rows can have no type. */
    @Query("SELECT COUNT(r) FROM Report r WHERE " + WAITING + " AND (r.type IS NULL OR r.type NOT IN " + COMPLAINT + ")")
    long countWaitingDisputes();

    @Query("SELECT COUNT(r) FROM Report r WHERE " + WAITING + " AND r.type IN " + COMPLAINT)
    long countWaitingComplaints();

    /** Every kind of report sent at or before this time that nobody has decided yet. */
    @Query("SELECT COUNT(r) FROM Report r WHERE " + WAITING + " AND r.reportedAt <= :before")
    long countWaitingSince(@Param("before") java.time.LocalDateTime before);

    /**
     * A report that is still open, or can still be appealed, about these chats, this gig, this order,
     * or this guest's stay (the stay problems are filed as reports on the property).
     */
    @Query("SELECT COUNT(r) > 0 FROM Report r WHERE (" + WAITING + " OR r.appealDeadline > :now) AND (r.chatThreadId IN :threadIds "
            + "OR r.job.id = :jobId OR (r.targetKind = 'GIG' AND r.targetId = :jobId) "
            + "OR (r.targetKind = 'MERCHANT_ORDER' AND r.targetId = :orderId) "
            + "OR (r.targetKind = 'PROPERTY' AND r.targetId = :propertyId AND r.reporter.id = :guestId))")
    boolean holdsChatPhotos(@Param("threadIds") Collection<Long> threadIds, @Param("jobId") Long jobId, @Param("orderId") Long orderId,
                            @Param("propertyId") Long propertyId, @Param("guestId") Long guestId,
                            @Param("now") java.time.LocalDateTime now);

    boolean existsByTypeAndReporterIdAndTargetUserIdAndStatusIn(
            ReportType type, Long reporterId, Long targetUserId, Collection<ReportStatus> statuses);

    boolean existsByTypeAndReporterIdAndTargetKindAndTargetIdAndStatusIn(
            ReportType type, Long reporterId, String targetKind, Long targetId, Collection<ReportStatus> statuses);

    /** Open reports and appeals that involve the user on either side. Blocks account deletion. */
    @Query("SELECT COUNT(r) > 0 FROM Report r WHERE (r.reporter.id = :userId OR r.targetUser.id = :userId) " +
            "AND r.status IN :statuses")
    boolean existsOpenForUser(@Param("userId") Long userId, @Param("statuses") Collection<ReportStatus> statuses);

    long countByTargetUserIdAndTypeAndStatusAndReportedAtAfterAndIdNot(Long targetUserId, com.wegotcha.backend.domain.ReportType type,
                                                                      ReportStatus status, java.time.LocalDateTime since, Long id);

    /** Reports about this person that an admin confirmed. */
    @Query("SELECT COUNT(r) > 0 FROM Report r WHERE r.targetUser.id = :userId AND r.reportedAt > :since AND r.status IN ("
            + "com.wegotcha.backend.domain.ReportStatus.RESOLVED, com.wegotcha.backend.domain.ReportStatus.REFUNDED)")
    boolean existsDecidedAgainst(@Param("userId") Long userId, @Param("since") java.time.LocalDateTime since);
}