package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateReviewRequest;
import com.wegotcha.backend.dto.CreateTargetReportRequest;
import com.wegotcha.backend.dto.ReportDTO;
import com.wegotcha.backend.dto.ReviewDTO;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.springframework.http.HttpStatus.*;

/** The client rates the store and the rider on a delivery order, or reports the rider. */
@Service
@RequiredArgsConstructor
public class OrderFeedbackService {
    static final String MERCHANT_ORDER = "MERCHANT_ORDER";

    private final MerchantOrderRepository merchantRepo;
    private final ReviewRepository reviewRepo;
    private final UserRepository userRepo;
    private final ReportRepository reportRepo;
    private final ChatMessageRepository chatMessageRepo;
    private final CurrentUser currentUser;
    private final ReportService reports;
    private final BusinessStaffService staff;

    /** What the client may act on: the rider's user, whether the order was delivered, and whether a report is allowed. */
    private record Target(User client, User rider, boolean delivered, boolean reportable, long threadId) {}

    private Target target(Long id) {
        MerchantOrder o = merchantRepo.findById(id).orElseThrow(OrderFeedbackService::notFound);
        return new Target(o.getClient(), o.getRider() == null ? null : o.getRider().getUser(),
                o.getStatus() == MerchantOrderStatus.DELIVERED,
                o.getPaymentSubmittedAt() != null || o.getPaymentMethod() == RiderPaymentMethod.COD,
                ChatNotificationService.deliveryThreadId(id));
    }

    private Target clientTarget(Long id, User caller) {
        Target t = target(id);
        if (!t.client().getId().equals(caller.getId())) throw notFound(); // never reveal someone else's order
        return t;
    }

    @Transactional
    public ReviewDTO rateRider(Long id, CreateReviewRequest req) {
        User caller = currentUser.requireNonAdmin();
        Target t = clientTarget(id, caller);
        if (!t.delivered() || t.rider() == null) throw new ResponseStatusException(CONFLICT, "You can only rate the rider after delivery");
        Review.WorkType type = Review.WorkType.MERCHANT_DELIVERY;
        if (reviewRepo.existsByReviewerIdAndWorkTypeAndWorkId(caller.getId(), type, id)) {
            throw new ResponseStatusException(CONFLICT, "You already rated this rider");
        }
        return saveReview(caller, t.rider(), type, id, req);
    }

    /** The client rates the store once per delivered order; it counts for the store, not for its owner as a person. */
    @Transactional
    public ReviewDTO rateStore(Long id, CreateReviewRequest req) {
        User caller = currentUser.requireNonAdmin();
        if (!clientTarget(id, caller).delivered()) throw new ResponseStatusException(CONFLICT, "You can only rate the store after delivery");
        Review.WorkType type = Review.WorkType.MERCHANT_STORE;
        if (reviewRepo.existsByReviewerIdAndWorkTypeAndWorkId(caller.getId(), type, id)) {
            throw new ResponseStatusException(CONFLICT, "You already rated this store");
        }
        Merchant store = merchantRepo.findById(id).orElseThrow(OrderFeedbackService::notFound).getMerchant();
        staff.refuseOwnWorkplace(BusinessKind.MERCHANT, store.getId(), caller);
        ReviewDTO saved = saveReview(caller, store.getOwner(), type, id, req);
        // The store is managed, so these are written when the transaction ends.
        List<Object[]> stats = reviewRepo.storeRatingStats(store.getId());
        if (!stats.isEmpty() && stats.get(0)[0] != null) {
            store.setRatingAverage(((Number) stats.get(0)[0]).doubleValue());
            store.setRatingCount(((Number) stats.get(0)[1]).intValue());
        }
        return saved;
    }

    private ReviewDTO saveReview(User caller, User reviewee, Review.WorkType type, Long id, CreateReviewRequest req) {
        List<String> photos = com.wegotcha.backend.common.UploadUrl.requirePhotos(req.getPhotos(), com.wegotcha.backend.controller.ReviewController.MAX_REVIEW_PHOTOS);
        reviewRepo.save(Review.builder().workType(type).workId(id).reviewer(caller)
                .revieweeId(reviewee.getId()).rating(req.getRating()).comment(req.getComment()).photos(photos).build());
        // Same user-level aggregate the other review flows feed.
        List<Review> all = reviewRepo.findPersonal(reviewee.getId());
        User rated = userRepo.findById(reviewee.getId()).orElse(reviewee);
        rated.setRatingAverage(all.stream().mapToInt(Review::getRating).average().orElse(0.0));
        rated.setRatingCount(all.size());
        userRepo.save(rated);
        return ReviewDTO.builder().workType(type).workId(id).revieweeId(rated.getId())
                .rating(req.getRating()).comment(req.getComment()).photos(photos).createdAt(ManilaTime.now()).build();
    }

    @Transactional
    public ReportDTO reportRider(Long id, CreateTargetReportRequest req) {
        User caller = currentUser.requireNonAdmin();
        Target t = clientTarget(id, caller);
        if (t.rider() == null || !t.reportable()) {
            throw new ResponseStatusException(CONFLICT, "You can report the rider once you've paid or the order is COD");
        }
        if (req.getReason() == null || !ReportService.TARGET_REPORT_REASONS.contains(req.getReason().trim())) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a valid report reason");
        }
        String kind = MERCHANT_ORDER;
        if (reportRepo.existsByTypeAndReporterIdAndTargetKindAndTargetIdAndStatusIn(ReportType.USER_REPORT, caller.getId(),
                kind, id, List.of(ReportStatus.PENDING, ReportStatus.APPEALED))) {
            throw new ResponseStatusException(CONFLICT, "You already have an active report for this order");
        }
        List<ChatMessage> recent = new ArrayList<>(chatMessageRepo.findTop10ByThreadIdOrderByCreatedAtDescIdDesc(t.threadId()));
        Collections.reverse(recent);
        String note = req.getNote() == null || req.getNote().isBlank() ? null
                : ChatSnapshotBuilder.cleanText(req.getNote().trim());
        Report report = reportRepo.save(Report.builder().reporter(caller).targetUser(t.rider())
                .type(ReportType.USER_REPORT).targetKind(kind).targetId(id)
                .chatThreadId(t.threadId()).chatSnapshot(ChatSnapshotBuilder.build(recent)).chatPhotos(ChatSnapshotBuilder.photos(recent))
                .reason(req.getReason().trim()).note(note).status(ReportStatus.PENDING).reportedAt(ManilaTime.now()).build());
        return reports.toDto(report, caller.getId());
    }

    private static ResponseStatusException notFound() { return new ResponseStatusException(NOT_FOUND, "Order not found"); }
}
