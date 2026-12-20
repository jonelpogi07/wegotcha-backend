package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.GigSourceType;
import com.wegotcha.backend.domain.Review;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ReviewRepository extends JpaRepository<Review, Long> {
    List<Review> findByRevieweeId(Long revieweeId);
    List<Review> findByReviewerId(Long reviewerId);
    Page<Review> findByRevieweeId(Long revieweeId, Pageable pageable);
    List<Review> findByWorkTypeAndWorkId(Review.WorkType workType, Long workId);
    Optional<Review> findByReviewerIdAndWorkTypeAndWorkId(Long reviewerId, Review.WorkType workType, Long workId);
    boolean existsByReviewerIdAndWorkTypeAndWorkId(Long reviewerId, Review.WorkType workType, Long workId);
    Optional<Review> findFirstByReviewerIdAndWorkTypeInAndWorkId(Long reviewerId, Collection<Review.WorkType> workTypes, Long workId);

    /** [avg, count] of clients' ratings on a merchant's or service's jobs. INVITE reviews key on application ids, so they are excluded. */
    @Query("select avg(r.rating), count(r) from Review r, JobPost j where r.workId = j.id"
        + " and r.workType <> com.wegotcha.backend.domain.Review.WorkType.INVITE"
        + " and j.sourceType = :type and j.targetProviderId = :providerId and r.reviewer.id = j.poster.id")
    List<Object[]> providerRatingStats(@Param("type") GigSourceType type, @Param("providerId") Long providerId);

    /** [avg, count] of guests' ratings on a property's stays. */
    @Query("select avg(r.rating), count(r) from Review r, StayBooking b where r.workType = com.wegotcha.backend.domain.Review.WorkType.STAY"
        + " and r.workId = b.id and b.property.id = :propertyId and r.reviewer.id = b.guest.id")
    List<Object[]> propertyRatingStats(@Param("propertyId") Long propertyId);
}