package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.domain.GigSourceType;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ReviewController {
    private final ReviewRepository reviewRepo;
    private final UserRepository userRepo;
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final ServiceProviderRepository serviceProviderRepo;
    private final MerchantRepository merchantRepo;
    private final StayBookingRepository stayBookingRepo;
    private final PropertyRepository propertyRepo;
    public static final int MAX_REVIEW_PHOTOS = 4;

    private final CurrentUser currentUser;
    private final com.wegotcha.backend.service.BusinessStaffService staff;

    /**
     * Unified rating endpoint: rate the counterparty for any completed work item.
     * workType: STANDARD (regular posted gig), INVITE (invited gigster), DIRECT_BOOKING (from-gigster/from-service).
     * workId: the job_post id for STANDARD/DIRECT_BOOKING, the application id for INVITE.
     */
    // Not an HTTP route: a client-chosen workType let one job be rated under several keys. createLegacy picks it.
    ReviewDTO rate(Review.WorkType workType, Long workId, CreateReviewRequest req) {
        User rater = currentUser.requireNonAdmin();
        if (req.getRating() == null || req.getRating() < 1 || req.getRating() > 5) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Rating must be between 1 and 5");
        }

        List<String> photos = UploadUrl.requirePhotos(req.getPhotos(), MAX_REVIEW_PHOTOS);
        Long jobId;
        Long applicationId = null;
        User reviewer;  // the person doing the rating
        User reviewee;  // the person being rated
        JobPost ratedJob;

        if (workType == Review.WorkType.STANDARD) {
            jobId = workId;
            JobPost job = jobRepo.findById(jobId).orElseThrow();
            ratedJob = job;
            if (job.getStatus() != JobStatus.COMPLETED) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "You can only rate a completed gig");
            }
            // Determine reviewer/reviewee based on who is rating
            if (job.getPoster().getId().equals(rater.getId())) {
                // Client/poster rating the gigster
                applicationId = job.getAcceptedApplicationId();
                if (applicationId == null) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT, "This gig has no accepted gigster to rate");
                }
                Application accepted = applicationRepo.findById(applicationId).orElse(null);
                if (accepted == null) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT, "This gig has no accepted gigster to rate");
                }
                reviewer = rater;
                reviewee = accepted.getApplicant();
            } else {
                // Gigster rating the client/poster
                boolean accepted = applicationRepo.existsByJobIdAndApplicantIdAndStatusIn(
                    jobId, rater.getId(), java.util.List.of(ApplicationStatus.ACCEPTED));
                if (!accepted) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.FORBIDDEN, "Only the client and the accepted gigster can rate this gig");
                }
                reviewer = rater;
                reviewee = job.getPoster();
            }
        } else if (workType == Review.WorkType.INVITE) {
            // workId is the application id
            applicationId = workId;
            Application app = applicationRepo.findById(applicationId).orElseThrow();
            JobPost job = app.getJob();
            ratedJob = job;
            if (job.getStatus() != JobStatus.COMPLETED) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "You can only rate a completed gig");
            }
            // INVITE flow: either the poster rates the invited gigster, or the gigster rates the poster
            if (app.getApplicant().getId().equals(rater.getId())) {
                // Gigster rating the poster
                if (app.getStatus() != ApplicationStatus.ACCEPTED) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT, "This invitation must be accepted before rating");
                }
                reviewer = rater;
                reviewee = job.getPoster();
            } else if (job.getPoster().getId().equals(rater.getId())) {
                // Poster rating the gigster
                if (app.getStatus() != ApplicationStatus.ACCEPTED) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT, "This invitation must be accepted before rating");
                }
                reviewer = rater;
                reviewee = app.getApplicant();
            } else {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Only the client and the invited gigster can rate this gig");
            }
        } else { // DIRECT_BOOKING
            jobId = workId;
            JobPost job = jobRepo.findById(jobId).orElseThrow();
            ratedJob = job;
            if (job.getStatus() != JobStatus.COMPLETED) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "You can only rate a completed gig");
            }
            User worker = resolveWorker(job);
            if (job.getPoster().getId().equals(rater.getId())) {
                if (worker == null) {
                    throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT, "This booking has no gigster to rate");
                }
                reviewer = rater;
                reviewee = worker;
            } else if (worker != null && worker.getId().equals(rater.getId())) {
                reviewer = rater;
                reviewee = job.getPoster();
            } else {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Only the client and the booked gigster can rate this gig");
            }
        }

        if (ratedJob.getSourceType() == GigSourceType.SERVICE) {
            staff.refuseOwnWorkplace(BusinessKind.SERVICE, ratedJob.getTargetProviderId(), rater);
        }

        // Idempotent: upsert the review
        // Job-keyed reviews may have been saved under the other job work type (or for the wrong person) by older code.
        Review existing = (workType == Review.WorkType.INVITE
            ? reviewRepo.findByReviewerIdAndWorkTypeAndWorkId(rater.getId(), workType, workId)
            : reviewRepo.findFirstByReviewerIdAndWorkTypeInAndWorkId(
                rater.getId(), List.of(Review.WorkType.STANDARD, Review.WorkType.DIRECT_BOOKING), workId)).orElse(null);
        if (existing != null) {
            Long previousReviewee = existing.getRevieweeId();
            existing.setWorkType(workType);
            existing.setRevieweeId(reviewee.getId());
            existing.setRating(req.getRating());
            existing.setComment(req.getComment() != null ? req.getComment() : existing.getComment());
            if (photos != null) existing.setPhotos(photos);
            reviewRepo.save(existing);
            if (previousReviewee != null && !previousReviewee.equals(reviewee.getId())) updateRatingAggregation(previousReviewee);
        } else {
            Review r = Review.builder()
                .workType(workType)
                .workId(workId)
                .reviewer(reviewer)
                .revieweeId(reviewee.getId())
                .rating(req.getRating())
                .comment(req.getComment())
                .photos(photos)
                .build();
            reviewRepo.save(r);
        }

        // Update reviewee's rating aggregation
        updateRatingAggregation(reviewee.getId());
        if (ratedJob.getPoster().getId().equals(rater.getId())) updateProviderAggregation(ratedJob);
        return toDto(workType, workId, reviewer, reviewee.getId(), req.getRating(), req.getComment(), photos);
    }


    /** Guests rate the property owner, owners rate the guest. One review per rater per stay. */
    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/stays/{id}/reviews")
    public ReviewDTO rateStay(@PathVariable Long id,
                              @jakarta.validation.Valid @RequestBody CreateReviewRequest req) {
        User rater = currentUser.requireNonAdmin();
        if (req.getRating() == null || req.getRating() < 1 || req.getRating() > 5) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Rating must be between 1 and 5");
        }
        StayBooking booking = stayBookingRepo.findById(id).orElseThrow(() ->
            new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        if (booking.getStatus() != StayStatus.COMPLETED) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "You can only rate a completed stay");
        }
        List<String> photos = UploadUrl.requirePhotos(req.getPhotos(), MAX_REVIEW_PHOTOS);
        boolean guestRated;
        User reviewee;
        if (booking.getGuest().getId().equals(rater.getId())) {
            staff.refuseOwnWorkplace(BusinessKind.PROPERTY, booking.getProperty().getId(), rater);
            reviewee = booking.getProperty().getOwner();
            guestRated = true;
        } else if (booking.getProperty().getOwner().getId().equals(rater.getId())) {
            reviewee = booking.getGuest();
            guestRated = false;
        } else {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the guest and the property owner can rate this stay");
        }

        Review existing = reviewRepo.findByReviewerIdAndWorkTypeAndWorkId(
                rater.getId(), Review.WorkType.STAY, id).orElse(null);
        if (existing != null) {
            existing.setRevieweeId(reviewee.getId());
            existing.setRating(req.getRating());
            existing.setComment(req.getComment() != null ? req.getComment() : existing.getComment());
            if (photos != null) existing.setPhotos(photos);
            reviewRepo.save(existing);
        } else {
            reviewRepo.save(Review.builder()
                .workType(Review.WorkType.STAY)
                .workId(id)
                .reviewer(rater)
                .revieweeId(reviewee.getId())
                .rating(req.getRating())
                .comment(req.getComment())
                .photos(photos)
                .build());
        }

        updateRatingAggregation(reviewee.getId());
        if (guestRated) updatePropertyAggregation(booking.getProperty());
        return toDto(Review.WorkType.STAY, id, rater, reviewee.getId(), req.getRating(), req.getComment(), photos);
    }

    /** A guest's rating also counts toward the property listing. */
    private void updatePropertyAggregation(Property property) {
        List<Object[]> rows = reviewRepo.propertyRatingStats(property.getId());
        if (rows.isEmpty() || rows.get(0)[0] == null) return;
        property.setRatingAverage(((Number) rows.get(0)[0]).doubleValue());
        property.setRatingCount(((Number) rows.get(0)[1]).intValue());
        propertyRepo.save(property);
    }

    /**
     * Who did the work: the accepted applicant (posted and merchant gigs), else the booked gigster,
     * else the owner of the booked service. A merchant or service id is never a user id.
     */
    private User resolveWorker(JobPost job) {
        if (job.getAcceptedApplicationId() != null) {
            return applicationRepo.findById(job.getAcceptedApplicationId()).map(Application::getApplicant).orElse(null);
        }
        if (job.getTargetGigsterId() != null) return userRepo.findById(job.getTargetGigsterId()).orElse(null);
        if (job.getSourceType() == GigSourceType.SERVICE && job.getTargetProviderId() != null) {
            return serviceProviderRepo.findById(job.getTargetProviderId()).map(ServiceProvider::getOwner).orElse(null);
        }
        return null;
    }

    /** A client's rating also counts toward the service the job came from. Stores are rated per order (OrderFeedbackService). */
    private void updateProviderAggregation(JobPost job) {
        Long pid = job.getTargetProviderId();
        if (pid == null || job.getSourceType() != GigSourceType.SERVICE) return;
        List<Object[]> rows = reviewRepo.providerRatingStats(GigSourceType.SERVICE, pid);
        if (rows.isEmpty() || rows.get(0)[0] == null) return;
        double avg = ((Number) rows.get(0)[0]).doubleValue();
        int count = ((Number) rows.get(0)[1]).intValue();
        serviceProviderRepo.findById(pid).ifPresent(p -> {
            p.setRatingAverage(avg);
            p.setRatingCount(count);
            serviceProviderRepo.save(p);
        });
    }

    /** The review the current user wrote for this job, or null (empty body) if none yet. */
    @GetMapping("/jobs/{jobId}/reviews/mine")
    public ReviewDTO mine(@PathVariable Long jobId) {
        User me = currentUser.requireNonAdmin();
        return reviewRepo.findFirstByReviewerIdAndWorkTypeInAndWorkId(
                me.getId(), List.of(Review.WorkType.STANDARD, Review.WorkType.DIRECT_BOOKING), jobId)
            .map(ReviewController::view)
            .orElse(null);
    }

    /** What clients said about a store. */
    @GetMapping("/merchants/{id}/reviews")
    public org.springframework.data.domain.Page<ReviewDTO> storeReviews(@PathVariable Long id, @RequestParam(defaultValue = "0") int page,
                                                                       @RequestParam(defaultValue = "20") int size) {
        return reviewRepo.findStoreReviews(id, paging(page, size)).map(ReviewController::view);
    }

    /** What clients said about a service. */
    @GetMapping("/service-providers/{id}/reviews")
    public org.springframework.data.domain.Page<ReviewDTO> serviceReviews(@PathVariable Long id, @RequestParam(defaultValue = "0") int page,
                                                                         @RequestParam(defaultValue = "20") int size) {
        return reviewRepo.findServiceReviews(id, paging(page, size)).map(ReviewController::view);
    }

    /** What guests said about a property. */
    @GetMapping("/properties/{id}/reviews")
    public org.springframework.data.domain.Page<ReviewDTO> propertyReviews(@PathVariable Long id, @RequestParam(defaultValue = "0") int page,
                                                                          @RequestParam(defaultValue = "20") int size) {
        return reviewRepo.findPropertyReviews(id, paging(page, size)).map(ReviewController::view);
    }

    private static org.springframework.data.domain.PageRequest paging(int page, int size) {
        return org.springframework.data.domain.PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
    }

    static ReviewDTO view(Review r) {
        return ReviewDTO.builder().id(r.getId()).workType(r.getWorkType()).workId(r.getWorkId())
            .reviewer(com.wegotcha.backend.mapper.UserMapper.toSummary(r.getReviewer()))
            .revieweeId(r.getRevieweeId()).rating(r.getRating()).comment(r.getComment()).photos(r.getPhotos())
            .createdAt(r.getCreatedAt()).build();
    }

    private void updateRatingAggregation(Long userId) {
        List<Review> reviews = reviewRepo.findPersonal(userId);
        User u = userRepo.findById(userId).orElse(null);
        if (u != null) {
            u.setRatingAverage(reviews.stream().mapToInt(Review::getRating).average().orElse(0.0));
            u.setRatingCount(reviews.size());
            userRepo.save(u);
        }
    }

    private ReviewDTO toDto(Review.WorkType workType, Long workId, User reviewer, Long revieweeId, Integer rating, String comment, List<String> photos) {
        ReviewDTO dto = ReviewDTO.builder()
            .workType(workType)
            .workId(workId)
            .reviewer(UserSummaryDTO.builder()
                .id(reviewer.getId())
                .fullName((reviewer.getFirstName() != null ? reviewer.getFirstName() : "") + " " + (reviewer.getLastName() != null ? reviewer.getLastName() : "").trim())
                .avatarUrl(reviewer.getProfileImage())
                .barangay(reviewer.getBarangay())
                .city(reviewer.getCity())
                .phoneVerified(Boolean.TRUE.equals(reviewer.getPhoneVerified()))
                .idVerified(reviewer.getIdVerifiedAt() != null)
                .ratingAverage(0.0)
                .ratingCount(0)
                .completedGigs(0)
                .build())
            .revieweeId(revieweeId)
            .rating(rating)
            .comment(comment)
            .photos(photos)
            .createdAt(com.wegotcha.backend.common.ManilaTime.now())
            .build();
        return dto;
    }

    /**
     * Kept so older app builds can still rate. The client's workType is ignored (it was always guessed wrong):
     * workId is the job id and the job decides who is rated, so one job can't be rated under several keys.
     */
    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/work-items/{workType}/{workId}/rate")
    public ReviewDTO rateWorkItem(@PathVariable Review.WorkType workType, @PathVariable Long workId,
                                  @jakarta.validation.Valid @RequestBody CreateReviewRequest req) {
        currentUser.requireNonAdmin();
        if (workType == Review.WorkType.INVITE) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Rate invited gigs from the job page");
        }
        return createLegacy(workId, req);
    }

    /** Legacy endpoint kept for backward compatibility; delegates to the unified endpoint. */
    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/jobs/{jobId}/reviews")
    public ReviewDTO createLegacy(@PathVariable Long jobId, @jakarta.validation.Valid @RequestBody CreateReviewRequest req) {
        JobPost job = jobRepo.findById(jobId).orElseThrow();
        // Gigs with an accepted application (posted, merchant) are STANDARD; bookings without one are DIRECT_BOOKING.
        Review.WorkType workType = job.getAcceptedApplicationId() != null
            ? Review.WorkType.STANDARD
            : Review.WorkType.DIRECT_BOOKING;
        // Delegate to the unified endpoint
        return rate(workType, jobId, req);
    }
}