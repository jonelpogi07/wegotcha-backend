package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.JobTiming;
import com.wegotcha.backend.domain.GigSourceType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Modifying;

public interface JobPostRepository extends JpaRepository<JobPost, Long> {
    @EntityGraph(attributePaths = {"poster"})
    List<JobPost> findWithPosterByIdIn(java.util.Collection<Long> ids);

    List<JobPost> findByPosterIdAndStatus(Long posterId, JobStatus status);

    /** Gigs that use up the poster's limit. Bookings do not. */
    @Query("SELECT COUNT(j) FROM JobPost j WHERE j.poster.id = :posterId " +
            "AND j.status IN (com.wegotcha.backend.domain.JobStatus.OPEN, com.wegotcha.backend.domain.JobStatus.IN_PROGRESS) " +
            "AND j.targetGigsterId IS NULL AND (j.sourceType IS NULL OR j.sourceType <> com.wegotcha.backend.domain.GigSourceType.SERVICE)")
    long countActiveGigs(@Param("posterId") Long posterId);

    /** Hired work that starts in this window and where nobody has arrived yet. */
    @Query("SELECT j FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.IN_PROGRESS AND j.acceptedApplicationId IS NOT NULL " +
            "AND j.arrivedAt IS NULL AND j.scheduledAt >= :from AND j.scheduledAt < :to")
    List<JobPost> findStarting(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Work where the gigster or provider arrived in this window and the client has not completed it yet. */
    @Query("SELECT j FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.IN_PROGRESS AND j.acceptedApplicationId IS NOT NULL " +
            "AND j.arrivedAt >= :from AND j.arrivedAt < :to")
    List<JobPost> findWaitingToBeCompleted(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Open gigs whose scheduled time has passed; ExpiredGigService closes these. */
    List<JobPost> findByStatusAndScheduledAtBefore(JobStatus status, LocalDateTime before);

    /** The poster is already dealing with someone: screening, an offer, or their price waiting for the gigster's reply. */
    String POSTER_IS_BUSY = "EXISTS (SELECT 1 FROM Application a WHERE a.job = j AND (a.status IN (" +
            "  com.wegotcha.backend.domain.ApplicationStatus.SCREENING, com.wegotcha.backend.domain.ApplicationStatus.OFFERED) " +
            "  OR (a.status = com.wegotcha.backend.domain.ApplicationStatus.PENDING " +
            "    AND a.offerStatus = com.wegotcha.backend.domain.OfferStatus.PENDING_APPLICANT)))";

    /** Open public gigs that may need a "still need help?" or "no applicants yet" alert, or closing. Bookings and gigs where the poster is busy with someone are left alone. */
    @Query("SELECT j.id FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.OPEN " +
            "AND (j.visibility IS NULL OR j.visibility = com.wegotcha.backend.domain.GigVisibility.PUBLIC) " +
            "AND (j.sourceType IS NULL OR j.sourceType = com.wegotcha.backend.domain.GigSourceType.STANDARD) " +
            "AND j.createdAt < :before " +
            "AND NOT " + POSTER_IS_BUSY)
    List<Long> findQuietOpenGigIds(@Param("before") LocalDateTime before);

    /** Screening someone or sending an offer or a price answers "still need help?", so that ask no longer counts down. */
    @org.springframework.transaction.annotation.Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE JobPost j SET j.stillOpenAt = :now, j.stillOpenAskedAt = NULL WHERE j.stillOpenAskedAt IS NOT NULL " +
            "AND " + POSTER_IS_BUSY)
    void clearAnsweredAsks(@Param("now") LocalDateTime now);

    /** Open direct bookings of a gigster or a service that were made and last edited before this. */
    @Query("SELECT j.id FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.OPEN " +
            "AND (j.targetGigsterId IS NOT NULL OR j.targetProviderId IS NOT NULL) " +
            "AND j.createdAt <= :before AND (j.updatedAt IS NULL OR j.updatedAt <= :before)")
    List<Long> findOldOpenBookingIds(@Param("before") LocalDateTime before);

    /**
     * Hired work where the arrival code was never used: after its start time, or without one after the hiring (any-day work gets longer).
     * A gig with an open report waits for the admin.
     */
    @Query("SELECT j.id FROM JobPost j, Application a WHERE a.id = j.acceptedApplicationId " +
            "AND j.status = com.wegotcha.backend.domain.JobStatus.IN_PROGRESS AND j.arrivedAt IS NULL " +
            "AND j.saidHappenedAt IS NULL AND j.flaggedAt IS NULL " +
            "AND (j.scheduledAt <= :before OR (j.scheduledAt IS NULL AND (COALESCE(a.statusChangedAt, j.updatedAt, j.createdAt) <= :anyDayBefore " +
            "  OR (j.timing = com.wegotcha.backend.domain.JobTiming.URGENT AND COALESCE(a.statusChangedAt, j.updatedAt, j.createdAt) <= :before)))) " +
            "AND NOT EXISTS (SELECT r.id FROM Report r WHERE r.job = j AND r.status IN (" +
            "  com.wegotcha.backend.domain.ReportStatus.PENDING, com.wegotcha.backend.domain.ReportStatus.APPEALED))")
    List<Long> findNeverArrivedIds(@Param("before") LocalDateTime before, @Param("anyDayBefore") LocalDateTime anyDayBefore);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM JobPost j WHERE j.id = :jobId")
    Optional<JobPost> findByIdForUpdate(@Param("jobId") Long jobId);

    /** The saved status. Locking a gig this transaction already loaded does not refresh its fields. */
    @Query("SELECT j.status FROM JobPost j WHERE j.id = :jobId")
    JobStatus findStatusById(@Param("jobId") Long jobId);

    @EntityGraph(attributePaths = {"poster"})
    Page<JobPost> findByPosterId(Long posterId, Pageable pageable);
    List<JobPost> findByPosterIdAndTargetGigsterIdAndStatusIn(Long posterId, Long targetGigsterId, java.util.Collection<com.wegotcha.backend.domain.JobStatus> statuses);

    long countByStatus(JobStatus status);

    /** {saved fee, amount, provider percent} of the owner's service bookings that have not been completed, cancelled or charged yet. */
    @Query("SELECT j.platformFee, j.amount, p.completionFeePercent FROM JobPost j, ServiceProvider p WHERE j.sourceType = com.wegotcha.backend.domain.GigSourceType.SERVICE " +
           "AND p.id = j.targetProviderId AND p.owner.id = :ownerId AND j.gigCoinCompletionProcessed = false " +
           "AND j.status IN (com.wegotcha.backend.domain.JobStatus.OPEN, com.wegotcha.backend.domain.JobStatus.IN_PROGRESS)")
    List<Object[]> findOpenServiceFees(@Param("ownerId") Long ownerId);

    /**
     * Open work that will charge this worker the gig fee: direct bookings, and gigs they were hired for.
     * Same rule as JobCompletionService. exceptJobId leaves out the booking being accepted (0 for none).
     */
    @Query("SELECT j FROM JobPost j WHERE j.gigCoinCompletionProcessed = false AND j.id <> :exceptJobId " +
           "AND (j.screeningFeePaid IS NULL OR j.screeningFeePaid = 0) " +
           "AND (j.sourceType IS NULL OR j.sourceType NOT IN (com.wegotcha.backend.domain.GigSourceType.SERVICE, com.wegotcha.backend.domain.GigSourceType.MERCHANT)) " +
           "AND ((j.targetGigsterId = :gigsterId AND j.status IN (com.wegotcha.backend.domain.JobStatus.OPEN, com.wegotcha.backend.domain.JobStatus.IN_PROGRESS)) " +
           "OR (j.targetGigsterId IS NULL AND j.status = com.wegotcha.backend.domain.JobStatus.IN_PROGRESS " +
           "AND EXISTS (SELECT a.id FROM Application a WHERE a.job = j AND a.applicant.id = :gigsterId " +
           "AND a.status = com.wegotcha.backend.domain.ApplicationStatus.ACCEPTED)))")
    List<JobPost> findOpenGigsWithFee(@Param("gigsterId") Long gigsterId, @Param("exceptJobId") Long exceptJobId);

    /** "I was not paid", not decided yet. Other reports about a gig, like one about the chat, do not stop it. */
    String NOT_PAID_OPEN = "p.reason = '" + com.wegotcha.backend.service.ReportService.NOT_PAID + "' AND p.status IN (" +
           "com.wegotcha.backend.domain.ReportStatus.PENDING, com.wegotcha.backend.domain.ReportStatus.APPEALED)";

    @Query("SELECT COUNT(p) > 0 FROM Report p WHERE p.job.id = :jobId AND " + NOT_PAID_OPEN)
    boolean hasOpenNotPaidReport(@Param("jobId") Long jobId);

    /** Work that the worker called done before saidDone, or that started and that nobody closed or called unfinished since the cutoff. */
    @Query("SELECT j.id FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.IN_PROGRESS " +
           "AND j.flaggedAt IS NULL AND NOT EXISTS (SELECT p.id FROM Report p WHERE p.job = j AND " + NOT_PAID_OPEN + ") AND (j.workerDoneAt <= :saidDone " +
           "OR (j.arrivedAt IS NULL AND j.saidHappenedAt <= :saidDone AND NOT EXISTS (SELECT r.id FROM Report r WHERE r.job = j AND r.status IN (" +
           "  com.wegotcha.backend.domain.ReportStatus.PENDING, com.wegotcha.backend.domain.ReportStatus.APPEALED))) " +
           "OR (j.arrivedAt <= :cutoff AND (j.notFinishedAt IS NULL OR j.notFinishedAt <= :cutoff)))")
    List<Long> findDueForAutoCompleteIds(@Param("cutoff") LocalDateTime cutoff, @Param("saidDone") LocalDateTime saidDone);

    @Query("SELECT COUNT(r) > 0 FROM Report r WHERE r.job.id = :jobId AND r.status IN (" +
           "com.wegotcha.backend.domain.ReportStatus.PENDING, com.wegotcha.backend.domain.ReportStatus.APPEALED)")
    boolean hasOpenReport(@Param("jobId") Long jobId);

    @Query("SELECT COUNT(j) FROM JobPost j, Application a WHERE a.id = j.acceptedApplicationId AND a.applicant.id = :workerId AND j.codeUnusedAt > :since")
    long countCodeUnused(@Param("workerId") Long workerId, @Param("since") LocalDateTime since);

    @Query("SELECT COUNT(j) FROM JobPost j WHERE j.poster.id = :posterId AND j.codeUnusedAt > :since")
    long countCodeUnusedByPoster(@Param("posterId") Long posterId, @Param("since") LocalDateTime since);

    /** Other work this person is hired for that starts in this window. */
    @Query("SELECT j FROM JobPost j, Application a WHERE a.id = j.acceptedApplicationId AND a.applicant.id = :workerId AND j.id <> :exceptId " +
           "AND j.status = com.wegotcha.backend.domain.JobStatus.IN_PROGRESS AND j.scheduledAt > :from AND j.scheduledAt < :to ORDER BY j.scheduledAt")
    List<JobPost> findHiredBetween(@Param("workerId") Long workerId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("exceptId") Long exceptId);

    /** Everything open this person posted, is hired for, or still has a request or application on. */
    @Query("SELECT j.id FROM JobPost j WHERE j.status IN (com.wegotcha.backend.domain.JobStatus.OPEN, com.wegotcha.backend.domain.JobStatus.IN_PROGRESS) " +
           "AND (j.poster.id = :userId OR EXISTS (SELECT a.id FROM Application a WHERE a.job = j AND a.applicant.id = :userId " +
           "AND ((j.status = com.wegotcha.backend.domain.JobStatus.IN_PROGRESS AND a.id = j.acceptedApplicationId) " +
           "OR (j.status = com.wegotcha.backend.domain.JobStatus.OPEN AND a.status NOT IN (com.wegotcha.backend.domain.ApplicationStatus.REJECTED, com.wegotcha.backend.domain.ApplicationStatus.CANCELLED))))) ORDER BY j.id")
    List<Long> findOpenIdsForUser(@Param("userId") Long userId);

    long countByFlaggedAtIsNotNull();
    @Query("SELECT COUNT(j) > 0 FROM JobPost j WHERE j.flaggedAt IS NOT NULL AND (j.poster.id = :userId " +
           "OR EXISTS (SELECT a.id FROM Application a WHERE a.id = j.acceptedApplicationId AND a.applicant.id = :userId))")
    boolean existsFlaggedForUser(@Param("userId") Long userId);
    @EntityGraph(attributePaths = {"poster"})
    Page<JobPost> findByFlaggedAtIsNotNull(Pageable pageable);

    /** Direct bookings of a gigster or a service this client still waits on. */
    @Query("SELECT COUNT(j) FROM JobPost j WHERE j.poster.id = :posterId AND j.status = com.wegotcha.backend.domain.JobStatus.OPEN " +
           "AND (j.targetGigsterId IS NOT NULL OR (j.sourceType = com.wegotcha.backend.domain.GigSourceType.SERVICE AND j.targetProviderId IS NOT NULL))")
    long countWaitingBookings(@Param("posterId") Long posterId);

    @Query("SELECT j.id FROM JobPost j WHERE j.targetProviderId = :providerId AND j.sourceType = com.wegotcha.backend.domain.GigSourceType.SERVICE " +
           "AND j.status = com.wegotcha.backend.domain.JobStatus.OPEN")
    List<Long> findOpenServiceBookingIds(@Param("providerId") Long providerId);

    boolean existsByTargetProviderIdAndSourceType(Long providerId, GigSourceType sourceType);
    boolean existsByTargetProviderIdAndSourceTypeAndStatusIn(Long providerId, GigSourceType sourceType, java.util.Collection<JobStatus> statuses);

    boolean existsByPosterIdAndStatusIn(Long posterId, java.util.Collection<JobStatus> statuses);
    long countBySourceType(GigSourceType sourceType);

    @Query("SELECT COUNT(j) FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.OPEN " +
           "AND j.timing = com.wegotcha.backend.domain.JobTiming.URGENT AND j.createdAt >= :startOfDay")
    long countUrgentOpenSince(@Param("startOfDay") LocalDateTime startOfDay);

    @Query("SELECT COALESCE(SUM(j.amount), 0) FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.COMPLETED")
    Double sumCompletedGigValue();

    @Query("SELECT COUNT(DISTINCT j.poster.id) FROM JobPost j WHERE j.poster.role = com.wegotcha.backend.domain.Role.USER")
    long countDistinctClients();

    @Query("SELECT j.poster.barangay, j.poster.city, COUNT(j) FROM JobPost j " +
           "WHERE j.poster.barangay IS NOT NULL AND j.poster.barangay <> '' " +
           "GROUP BY j.poster.barangay, j.poster.city ORDER BY COUNT(j) DESC")
    List<Object[]> topBarangayGigCounts();

    @Query("SELECT j.poster.barangay, j.poster.city, COUNT(j) FROM JobPost j " +
           "WHERE j.status = com.wegotcha.backend.domain.JobStatus.COMPLETED " +
           "AND j.poster.barangay IS NOT NULL AND j.poster.barangay <> '' " +
           "GROUP BY j.poster.barangay, j.poster.city")
    List<Object[]> topBarangayCompletedCounts();

    @Query("SELECT j FROM JobPost j WHERE " +
           "(:hasStatus = false OR j.status = :status) " +
           "AND (:q = '' OR LOCATE(LOWER(:q), LOWER(j.title)) > 0 " +
           "  OR LOCATE(LOWER(:q), LOWER(j.description)) > 0 " +
           "  OR LOCATE(LOWER(:q), LOWER(j.poster.email)) > 0 " +
           "  OR LOCATE(LOWER(:q), LOWER(CONCAT(COALESCE(j.poster.firstName, ''), ' ', COALESCE(j.poster.lastName, '')))) > 0) " +
           "AND (:barangay = '' OR LOWER(TRIM(j.barangay)) = LOWER(TRIM(:barangay))) " +
           "AND (:city = '' OR LOWER(TRIM(j.city)) = LOWER(TRIM(:city))) " +
           "AND (:urgentToday = false OR (j.status = com.wegotcha.backend.domain.JobStatus.OPEN " +
           "  AND j.timing = com.wegotcha.backend.domain.JobTiming.URGENT " +
           "  AND j.createdAt >= :startOfDay)) " +
           "AND (:scheduled = false OR j.timing = com.wegotcha.backend.domain.JobTiming.SCHEDULED) " +
           "AND (:flexible = false OR j.timing = com.wegotcha.backend.domain.JobTiming.FLEXIBLE) " +
           "AND (:hasStartDate = false OR j.createdAt >= :startDate) " +
           "AND (:hasEndDate = false OR j.createdAt < :endDate) " +
           "AND (:hasTimeStart = false OR function('to_char', j.createdAt, 'HH24MISS.US') >= :timeStartKey) " +
           "AND (:hasTimeEnd = false OR " +
           "  (:timeEndInclusive = true AND function('to_char', j.createdAt, 'HH24MISS.US') <= :timeEndKey) " +
           "  OR (:timeEndInclusive = false AND function('to_char', j.createdAt, 'HH24MISS.US') < :timeEndKey))")
    Page<JobPost> searchAllForAdmin(@Param("hasStatus") boolean hasStatus,
                                    @Param("status") JobStatus status,
                                    @Param("q") String q,
                                    @Param("barangay") String barangay,
                                    @Param("city") String city,
                                    @Param("urgentToday") boolean urgentToday,
                                    @Param("scheduled") boolean scheduled,
                                    @Param("flexible") boolean flexible,
                                    @Param("startOfDay") LocalDateTime startOfDay,
                                    @Param("hasStartDate") boolean hasStartDate,
                                    @Param("startDate") LocalDateTime startDate,
                                    @Param("hasEndDate") boolean hasEndDate,
                                    @Param("endDate") LocalDateTime endDate,
                                    @Param("hasTimeStart") boolean hasTimeStart,
                                    @Param("timeStartKey") String timeStartKey,
                                    @Param("hasTimeEnd") boolean hasTimeEnd,
                                    @Param("timeEndKey") String timeEndKey,
                                    @Param("timeEndInclusive") boolean timeEndInclusive,
                                    Pageable pageable);

    @EntityGraph(attributePaths = {"poster"})
    @Query("SELECT j FROM JobPost j WHERE j.status = com.wegotcha.backend.domain.JobStatus.OPEN " +
            "AND j.poster.role <> com.wegotcha.backend.domain.Role.ADMIN AND COALESCE(j.poster.enabled, true) = true " +
            "AND (:q = '' OR LOCATE(LOWER(:q), LOWER(j.title)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(j.description)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(j.barangay)) > 0 OR LOCATE(LOWER(:q), LOWER(j.city)) > 0) " +
            "AND (:category IS NULL OR j.category = :category) " +
            "AND (:barangay = '' OR LOWER(TRIM(j.barangay)) = LOWER(TRIM(:barangay))) " +
            "AND (:city = '' OR LOWER(TRIM(j.city)) = LOWER(TRIM(:city))) " +
            "AND (:minPay IS NULL OR j.amount >= :minPay) " +
            "AND (:compensationTypes IS NULL OR j.compensationType IN :compensationTypes) " +
            "AND (:timings IS NULL OR j.timing IN :timings) " +
            "AND (:negotiableOnly IS NULL OR :negotiableOnly = false OR j.isNegotiable = true) " +
            // A scheduled gig whose time has passed can no longer be done; keep it out of the feed.
            // Written without NOT(...) so a NULL timing or date keeps the gig instead of making the row unknown.
            "AND (j.timing IS NULL OR j.timing <> com.wegotcha.backend.domain.JobTiming.SCHEDULED " +
            "  OR j.scheduledAt IS NULL OR j.scheduledAt >= :now) " +
            "AND (j.visibility IS NULL OR j.visibility = com.wegotcha.backend.domain.GigVisibility.PUBLIC " +
            "  OR :isAdmin = true " +
            "  OR (:providerId IS NOT NULL AND j.targetProviderId = :providerId)) " +
            // The viewer's own gigs are in their own list.
            "AND (:viewerId IS NULL OR j.poster.id <> :viewerId) " +
            "AND (:savedBy IS NULL OR j.id IN (SELECT f.businessId FROM Favorite f WHERE f.userId = :savedBy AND f.kind = com.wegotcha.backend.domain.SavedKind.GIG)) " +
            // timing is saved as text, so sorting by the column itself would put FLEXIBLE first.
            // Gigs near home come first in the usual order, then the rest by distance; without a home pin all are 0.
            // Uses the middle of the 500 m grid square, like the distance shown: the exact place stays private.
            "ORDER BY CASE WHEN :nearSq >= 1000000 THEN 0.0 WHEN " + GIG_DISTANCE_SQ + " <= :nearSq THEN 0.0 ELSE " + GIG_DISTANCE_SQ + " END, " +
            "CASE j.timing WHEN com.wegotcha.backend.domain.JobTiming.URGENT THEN 0 " +
            "  WHEN com.wegotcha.backend.domain.JobTiming.SCHEDULED THEN 1 ELSE 2 END, j.createdAt DESC, j.id DESC")
    Page<JobPost> searchOpenJobs(@Param("q") String q,
                                 @Param("category") com.wegotcha.backend.domain.JobCategory category,
                                 @Param("barangay") String barangay,
                                 @Param("city") String city,
                                 @Param("minPay") Double minPay,
                                 @Param("compensationTypes") List<com.wegotcha.backend.domain.CompensationType> compensationTypes,
                                 @Param("timings") List<com.wegotcha.backend.domain.JobTiming> timings,
                                 @Param("negotiableOnly") Boolean negotiableOnly,
                                 @Param("now") java.time.LocalDateTime now,
                                 @Param("viewerId") Long viewerId,
                                 @Param("providerId") Long providerId,
                                 @Param("isAdmin") boolean isAdmin,
                                 @Param("homeLat") double homeLat,
                                 @Param("homeLng") double homeLng,
                                 @Param("lngScale") double lngScale,
                                 @Param("nearSq") double nearSq,
                                 @Param("savedBy") Long savedBy,
                                 Pageable pageable);

    /** Squared distance from the viewer's home, in degrees of latitude. */
    String GIG_DISTANCE_SQ = "(((floor(j.locationLat * 200) + 0.5) / 200 - :homeLat) * ((floor(j.locationLat * 200) + 0.5) / 200 - :homeLat)" +
            " + ((floor(j.locationLng * 200) + 0.5) / 200 - :homeLng) * ((floor(j.locationLng * 200) + 0.5) / 200 - :homeLng) * :lngScale)";
    /** nearSq for someone without a home pin: the distance is not used. */
    double ANYWHERE = 1_000_000;

}