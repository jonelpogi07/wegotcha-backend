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

    boolean existsByTypeAndReporterIdAndTargetUserIdAndStatusIn(
            ReportType type, Long reporterId, Long targetUserId, Collection<ReportStatus> statuses);

    boolean existsByTypeAndReporterIdAndTargetKindAndTargetIdAndStatusIn(
            ReportType type, Long reporterId, String targetKind, Long targetId, Collection<ReportStatus> statuses);

    /** Open reports and appeals that involve the user on either side. Blocks account deletion. */
    @Query("SELECT COUNT(r) > 0 FROM Report r WHERE (r.reporter.id = :userId OR r.targetUser.id = :userId) " +
            "AND r.status IN :statuses")
    boolean existsOpenForUser(@Param("userId") Long userId, @Param("statuses") Collection<ReportStatus> statuses);

    @Query("SELECT r FROM Report r WHERE r.status = :status AND r.appealDeadline IS NOT NULL AND r.appealDeadline < :now")
    List<Report> findDueForRefund(@Param("status") ReportStatus status, @Param("now") java.time.LocalDateTime now);

}