package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.JobStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

public interface ApplicationRepository extends JpaRepository<Application, Long>, JpaSpecificationExecutor<Application> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Application a WHERE a.id = :applicationId")
    Optional<Application> findByIdForUpdate(@Param("applicationId") Long applicationId);

    List<Application> findByJobId(Long jobId);
    Optional<Application> findFirstByJobIdAndStatus(Long jobId, ApplicationStatus status);
    boolean existsByJobId(Long jobId);
    boolean existsByJobIdAndStatusIn(Long jobId, Collection<ApplicationStatus> statuses);
    boolean existsByJobIdAndApplicantIdAndStatusIn(Long jobId, Long applicantId, Collection<ApplicationStatus> statuses);
    boolean existsByJobIdAndApplicantId(Long jobId, Long applicantId);
    long countByJobId(Long jobId);
    long countByJobIdAndApplicantIdAndStatusIn(Long jobId, Long applicantId, Collection<ApplicationStatus> statuses);
    long countByJobIdAndStatusNot(Long jobId, com.wegotcha.backend.domain.ApplicationStatus status);
    long countByJobIdAndStatusNotIn(Long jobId, Collection<ApplicationStatus> statuses);
    Optional<Application> findFirstByJobIdAndApplicantIdAndStatusInOrderByCreatedAtDesc(
            Long jobId, Long applicantId, Collection<ApplicationStatus> statuses);
    List<Application> findByApplicantId(Long applicantId);
    /** A provider's own bookings, newest first. */
    @EntityGraph(attributePaths = {"job", "job.poster", "applicant"})
    List<Application> findByJobSourceTypeAndJobTargetProviderIdOrderByIdDesc(com.wegotcha.backend.domain.GigSourceType type, Long providerId, Pageable pageable);
    List<Application> findByApplicantIdOrJobPosterId(Long applicantId, Long posterId);

    @EntityGraph(attributePaths = {"job", "applicant", "job.poster"})
    Page<Application> findByJobId(Long jobId, Pageable pageable);

    @EntityGraph(attributePaths = {"job", "applicant", "job.poster"})
    Page<Application> findByApplicantId(Long applicantId, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"job", "applicant", "job.poster"})
    Page<Application> findAll(Specification<Application> spec, Pageable pageable);

    long countByStatus(ApplicationStatus status);

    /** Hired gigs this user still has to do. Blocks account deletion. */
    @Query("SELECT COUNT(a) > 0 FROM Application a WHERE a.applicant.id = :userId " +
           "AND a.status = com.wegotcha.backend.domain.ApplicationStatus.ACCEPTED " +
           "AND a.job.status IN :statuses")
    boolean existsAcceptedForUserInJobStatuses(@Param("userId") Long userId,
                                               @Param("statuses") Collection<JobStatus> statuses);

    @Query("SELECT a.status, COUNT(a) FROM Application a GROUP BY a.status")
    List<Object[]> countGroupedByStatus();

    @Query("SELECT COUNT(DISTINCT a.applicant.id) FROM Application a WHERE a.applicant.role = com.wegotcha.backend.domain.Role.USER")
    long countDistinctGigsters();
}