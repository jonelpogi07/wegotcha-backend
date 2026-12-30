package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateChatReportRequest;
import com.wegotcha.backend.dto.CreateTargetReportRequest;
import com.wegotcha.backend.dto.CreateReportRequest;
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

    /** A no-show can be reported until the arrival code is used. Someone who cancels after accepting can always be reported. */
    public static void requireNoShowReportable(JobPost job) {
        if (job.getStatus() == JobStatus.CANCELLED && job.getAcceptedApplicationId() != null) return;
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

    @Transactional
    public ReportDTO createReport(User reporter, CreateReportRequest req) {
        JobPost job = jobRepo.findById(req.getJobId()).orElseThrow();
        Application application = null;
        User targetUser = null;

        boolean isPoster = job.getPoster() != null && job.getPoster().getId().equals(reporter.getId());
        if (req.getApplicationId() != null) {
            application = applicationRepo.findById(req.getApplicationId()).orElseThrow();
            targetUser = application.getApplicant().getId().equals(reporter.getId()) ? job.getPoster() : application.getApplicant();
        } else {
            targetUser = job.getPoster();
        }

        if (!isPoster && (application == null || !application.getApplicant().getId().equals(reporter.getId()))) {
            throw new ResponseStatusException(FORBIDDEN, "Only the poster or an applicant of this gig can report it");
        }
        if (job.getReportId() != null) {
            throw new ResponseStatusException(CONFLICT, "A report already exists for this gig");
        }
        if (job.getArrivedAt() != null || job.getStatus() == JobStatus.IN_PROGRESS) requireNoShowReportable(job);

        Report r = Report.builder()
            .reporter(reporter)
            .targetUser(targetUser)
            .job(job)
            .application(application)
            .reason(req.getReason())
            .note(req.getNote())
            .status(ReportStatus.PENDING)
            .reportedAt(ManilaTime.now())
            .appealDeadline(ManilaTime.now().plusHours(24))
            .build();
        reportRepo.save(r);

        // Update job/application with report info
        job.setReportId(r.getId());
        job.setReportedAt(ManilaTime.now());
        job.setAppealDeadline(ManilaTime.now().plusHours(24));
        jobRepo.save(job);

        if (application != null) {
            application.setReportId(r.getId());
            applicationRepo.save(application);
        }

        boolean reporterIsClient = reporter.getId().equals(job.getPoster().getId());
        chatNotificationService.postReportNotice(r, reporterIsClient ? "Client" : "Gigster");

        return toDto(r);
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

    public ReportDTO toDto(Report r) {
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
        if (threadId == null || threadId <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Only gig conversation threads can be reported here");
        }
        if (!CHAT_REPORT_REASONS.contains(req.getReason())) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a valid report reason");
        }

        Application application = applicationRepo.findByIdForUpdate(threadId).orElseThrow();
        JobPost job = application.getJob();
        User applicant = application.getApplicant();
        Long reporterId = reporter.getId();
        Long applicantId = applicant.getId();
        Long posterId = job.getPoster().getId();
        if (!reporterId.equals(applicantId) && !reporterId.equals(posterId)) {
            throw new ResponseStatusException(FORBIDDEN, "Only participants in this chat can report it");
        }

        User target = reporterId.equals(applicantId) ? job.getPoster() : applicant;
        if (reporterId.equals(target.getId())) {
            throw new ResponseStatusException(BAD_REQUEST, "You cannot report yourself");
        }
        if (reportRepo.existsByTypeAndReporterIdAndChatThreadIdAndTargetUserIdAndStatusIn(
                ReportType.CHAT_REPORT,
                reporterId,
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
        Report report = Report.builder()
            .reporter(reporter)
            .targetUser(target)
            .job(job)
            .application(application)
            .type(ReportType.CHAT_REPORT)
            .chatThreadId(threadId)
            .chatSnapshot(ChatSnapshotBuilder.build(recentMessages))
            .reason(req.getReason())
            .note(note)
            .status(ReportStatus.PENDING)
            .reportedAt(ManilaTime.now())
            .build();
        return toDto(reportRepo.save(report));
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
