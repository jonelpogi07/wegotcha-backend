package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateChatReportRequest;
import com.wegotcha.backend.dto.CreateTargetReportRequest;
import com.wegotcha.backend.dto.NoShowReportRequest;
import com.wegotcha.backend.dto.ReportDTO;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.FORBIDDEN;

@Service
@RequiredArgsConstructor
public class ReportService {
    /** Allowed reasons for user and listing reports (shown in the app's report sheet). */
    public static final List<String> TARGET_REPORT_REASONS = List.of(
        "SPAM", "SCAM", "HARASSMENT", "INAPPROPRIATE", "FAKE_LISTING", "OTHER");
    private static final Set<String> TARGET_LISTING_KINDS = Set.of("GIG", "MERCHANT", "SERVICE", "PROPERTY");

    private static final Set<String> CHAT_REPORT_REASONS = Set.of(
        "Data farming / Asking for personal info",
        "Off-platform contact or payment request",
        "Scam / Fake gig",
        "Harassment / Abusive behavior",
        "Other"
    );

    private final ReportRepository reportRepo;
    private final UserRepository userRepo;
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final ChatMessageRepository chatMessageRepo;
    private final ChatNotificationService chatNotificationService;
    private final MerchantRepository merchantRepo;
    private final ServiceProviderRepository serviceProviderRepo;
    private final PropertyRepository propertyRepo;
    private final StayBookingRepository stayRepo;
    private final MerchantOrderRepository orderRepo;

    /** The reason of an "I was not paid" report. JobPostRepository finds them by it. */
    public static final String NOT_PAID = "Not paid, reported by gigster";
    static final int CANCELLED_REPORT_DAYS = 7;

    /** A no-show can be reported until the arrival code is used. Hired work that was cancelled can be reported for a week, but not by the one who cancelled it. */
    public static void requireNoShowReportable(JobPost job, Long reporterId) {
        if (job.getStatus() == JobStatus.CANCELLED && job.getAcceptedApplicationId() != null) {
            if (reporterId.equals(job.getCancelledById())) throw new ResponseStatusException(CONFLICT, "You cancelled this gig, so you can't report it");
            java.time.LocalDateTime ended = job.getCancelledAt() != null ? job.getCancelledAt() : job.getUpdatedAt();
            if (ended != null && ended.isBefore(ManilaTime.now().minusDays(CANCELLED_REPORT_DAYS))) {
                throw new ResponseStatusException(CONFLICT, "A cancelled gig can be reported for " + CANCELLED_REPORT_DAYS + " days only");
            }
            return;
        }
        if (job.getArrivedAt() != null) {
            throw new ResponseStatusException(CONFLICT, "The arrival code was used, so a no-show can't be reported");
        }
        if (job.getStatus() != JobStatus.IN_PROGRESS) {
            throw new ResponseStatusException(CONFLICT, "You can only report a no-show on a gig that is in progress");
        }
        if (job.getScheduledAt() != null && ManilaTime.now().isBefore(job.getScheduledAt())) {
            throw new ResponseStatusException(CONFLICT, "You can report a no-show after the start time");
        }
    }

    public static String noShowReason(JobPost job, NoShowReportRequest req, String by) {
        if (job.getArrivedAt() != null) return "Cancelled after arriving, reported by " + by;
        return (req != null && "CANCELLED".equals(req.kind()) ? "Cancelled, reported by " : "No-show reported by ") + by;
    }

    public static String noShowNote(NoShowReportRequest req) {
        return req == null || req.note() == null || req.note().isBlank() ? null : ChatSnapshotBuilder.cleanText(req.note().trim());
    }

    /**
     * User or listing report. These never affect gigs, GigCoins or the appeal window:
     * admins dismiss or resolve them, and may suspend the reported user.
     */
    @Transactional
    public ReportDTO createTargetReport(User reporter, CreateTargetReportRequest req) {
        if (req.getReason() == null || !TARGET_REPORT_REASONS.contains(req.getReason().trim())) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a valid report reason");
        }
        ReportType type;
        if (req.getType() == null || req.getType().isBlank()) {
            type = req.getTargetUserId() != null ? ReportType.USER_REPORT : ReportType.LISTING_REPORT;
        } else if ("USER_REPORT".equalsIgnoreCase(req.getType())) {
            type = ReportType.USER_REPORT;
        } else if ("LISTING_REPORT".equalsIgnoreCase(req.getType())) {
            type = ReportType.LISTING_REPORT;
        } else {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a valid report type");
        }

        String note = req.getNote() == null || req.getNote().isBlank()
            ? null
            : ChatSnapshotBuilder.cleanText(req.getNote().trim());
        List<ReportStatus> active = List.of(ReportStatus.PENDING, ReportStatus.APPEALED);

        User target = null;
        String kind = null;
        Long targetId = null;
        if (type == ReportType.USER_REPORT) {
            if (req.getTargetUserId() == null) {
                throw new ResponseStatusException(BAD_REQUEST, "Choose a user to report");
            }
            if (req.getTargetUserId().equals(reporter.getId())) {
                throw new ResponseStatusException(BAD_REQUEST, "You cannot report yourself");
            }
            target = userRepo.findById(req.getTargetUserId()).orElseThrow();
            if (reportRepo.existsByTypeAndReporterIdAndTargetUserIdAndStatusIn(
                    ReportType.USER_REPORT, reporter.getId(), target.getId(), active)) {
                throw new ResponseStatusException(CONFLICT, "You already have an active report for this user");
            }
        } else {
            if (req.getTargetKind() == null || !TARGET_LISTING_KINDS.contains(req.getTargetKind().trim().toUpperCase())) {
                throw new ResponseStatusException(BAD_REQUEST, "Choose a valid listing type");
            }
            if (req.getTargetId() == null) {
                throw new ResponseStatusException(BAD_REQUEST, "Choose a listing to report");
            }
            kind = req.getTargetKind().trim().toUpperCase();
            targetId = req.getTargetId();
            // The owner is the reported party: admins can suspend them, and an open report holds their account deletion.
            target = listingOwner(kind, targetId);
            if (target != null && target.getId().equals(reporter.getId())) {
                throw new ResponseStatusException(BAD_REQUEST, "You cannot report your own listing");
            }
            if (reportRepo.existsByTypeAndReporterIdAndTargetKindAndTargetIdAndStatusIn(
                    ReportType.LISTING_REPORT, reporter.getId(), kind, targetId, active)) {
                throw new ResponseStatusException(CONFLICT, "You already have an active report for this listing");
            }
        }

        Report report = Report.builder()
            .reporter(reporter)
            .targetUser(target)
            .type(type)
            .targetKind(kind)
            .targetId(targetId)
            .reason(req.getReason().trim())
            .note(note)
            .status(ReportStatus.PENDING)
            .reportedAt(ManilaTime.now())
            .build();
        return toDto(reportRepo.save(report));
    }

    /** What one of the two people sees. Someone reported for their profile, chat or listing does not learn who did it or read the words. */
    public ReportDTO toDto(Report r, Long viewerId) {
        ReportDTO d = toDto(r);
        if (r.getType() != ReportType.GIG_REPORT && (r.getReporter() == null || !r.getReporter().getId().equals(viewerId))) {
            d.setReporterId(null);
            d.setNote(null);
            d.setAppealReason(null);
            // The stay or order number would tell them who reported.
            if (r.getType() == ReportType.CHAT_REPORT) {
                d.setTargetKind(null);
                d.setTargetId(null);
            }
        }
        return d;
    }

    private ReportDTO toDto(Report r) {
        ReportDTO d = new ReportDTO();
        d.setId(r.getId());
        d.setReporterId(r.getReporter() != null ? r.getReporter().getId() : null);
        d.setTargetUserId(r.getTargetUser() != null ? r.getTargetUser().getId() : null);
        d.setJobId(r.getJob() != null ? r.getJob().getId() : null);
        d.setApplicationId(r.getApplication() != null ? r.getApplication().getId() : null);
        d.setType(r.getType());
        d.setTargetKind(r.getTargetKind());
        d.setTargetId(r.getTargetId());
        d.setReason(r.getReason());
        d.setNote(r.getNote());
        d.setStatus(r.getStatus());
        d.setReportedAt(r.getReportedAt());
        d.setAppealDeadline(r.getAppealDeadline());
        d.setAppealReason(r.getNote());
        d.setAppealedAt(r.getAppealedAt());
        d.setRefunded(r.getRefunded());
        d.setRefundedAt(r.getRefundedAt());
        return d;
    }

    @Transactional
    public ReportDTO createChatReport(User reporter, Long threadId, CreateChatReportRequest req) {
        if (threadId == null) throw new ResponseStatusException(BAD_REQUEST, "This conversation can't be reported");
        if (!CHAT_REPORT_REASONS.contains(req.getReason())) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a valid report reason");
        }

        Report.ReportBuilder report = Report.builder();
        User target = chatTarget(reporter.getId(), threadId, report);
        if (reporter.getId().equals(target.getId())) {
            throw new ResponseStatusException(BAD_REQUEST, "You cannot report yourself");
        }
        if (reportRepo.existsByTypeAndReporterIdAndChatThreadIdAndTargetUserIdAndStatusIn(
                ReportType.CHAT_REPORT,
                reporter.getId(),
                threadId,
                target.getId(),
                List.of(ReportStatus.PENDING, ReportStatus.APPEALED))) {
            throw new ResponseStatusException(CONFLICT, "You already have an active report for this conversation");
        }

        List<ChatMessage> recentMessages =
            new ArrayList<>(chatMessageRepo.findTop10ByThreadIdOrderByCreatedAtDescIdDesc(threadId));
        Collections.reverse(recentMessages);
        String note = req.getNote() == null || req.getNote().isBlank()
            ? null
            : ChatSnapshotBuilder.cleanText(req.getNote().trim());
        return toDto(reportRepo.save(report
            .reporter(reporter)
            .targetUser(target)
            .type(ReportType.CHAT_REPORT)
            .chatThreadId(threadId)
            .chatSnapshot(ChatSnapshotBuilder.build(recentMessages))
            .chatPhotos(ChatSnapshotBuilder.photos(recentMessages))
            .reason(req.getReason())
            .note(note)
            .status(ReportStatus.PENDING)
            .reportedAt(ManilaTime.now())
            .build()));
    }

    /**
     * The other person in the reporter's chat, and on {@code report} what it is about. The gig application,
     * stay or order is locked, so two taps cannot file two reports.
     */
    private User chatTarget(Long reporterId, long threadId, Report.ReportBuilder report) {
        User one, two;
        Long orderId = ChatNotificationService.orderIdOf(threadId);
        if (threadId > 0) {
            Application application = applicationRepo.findByIdForUpdate(threadId).orElseThrow();
            JobPost job = application.getJob();
            report.job(job).application(application);
            one = application.getApplicant();
            two = job.getPoster();
        } else if (orderId != null) {
            MerchantOrder order = orderRepo.findByIdForUpdate(orderId).orElseThrow();
            report.targetKind("MERCHANT_ORDER").targetId(orderId);
            User rider = order.getRider() == null ? null : order.getRider().getUser();
            one = ChatNotificationService.isPickupThread(threadId) ? rider : order.getClient();
            two = ChatNotificationService.isDeliveryThread(threadId) ? rider : order.getMerchant().getOwner();
        } else if (ChatNotificationService.isStayThread(threadId)) {
            StayBooking stay = stayRepo.findByIdForUpdate(-threadId - ChatNotificationService.STAY_THREAD_BASE).orElseThrow();
            report.targetKind("STAY_BOOKING").targetId(stay.getId());
            one = stay.getGuest();
            two = stay.getProperty().getOwner();
        } else {
            throw new ResponseStatusException(BAD_REQUEST, "This conversation can't be reported");
        }

        boolean first = one != null && reporterId.equals(one.getId());
        if (!first && (two == null || !reporterId.equals(two.getId()))) {
            throw new ResponseStatusException(FORBIDDEN, "Only participants in this chat can report it");
        }
        User other = first ? two : one;
        if (other == null) throw new ResponseStatusException(BAD_REQUEST, "There is no rider on this order");
        return other;
    }

    /** Owner of a reported listing. Throws 404 (NoSuchElementException) when the listing does not exist. */
    private User listingOwner(String kind, Long id) {
        return switch (kind) {
            case "GIG" -> jobRepo.findById(id).orElseThrow().getPoster();
            case "MERCHANT" -> merchantRepo.findById(id).orElseThrow().getOwner();
            case "SERVICE" -> serviceProviderRepo.findById(id).orElseThrow().getOwner();
            case "PROPERTY" -> propertyRepo.findById(id).orElseThrow().getOwner();
            default -> throw new ResponseStatusException(BAD_REQUEST, "Choose a valid listing type");
        };
    }
}
