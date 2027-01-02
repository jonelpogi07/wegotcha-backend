package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ChatMessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;

/**
 * Turns automated gig, report and stay events into notifications. Price steps also leave a one-line
 * {@code marker} row in the chat, and report/appeal cards still go into the report thread (-reportId)
 * because the report card holds the Appeal button.
 */
@Service
@RequiredArgsConstructor
public class ChatNotificationService {
    /** Said to the client when somebody is hired; an accepted invitation is not a hire yet. */
    private static final String SHOW_CODE = " When they arrive, open the gig and show your arrival code.";

    /** Gig-level system threads for the poster use ids at or below -GIG_THREAD_BASE; report threads use -reportId. */
    public static final long GIG_THREAD_BASE = 1_000_000_000L;
    /** Stay threads sit below the gig range; report threads stay above it. */
    public static final long STAY_THREAD_BASE = 2_000_000_000L;

    public static long gigThreadId(Long jobId) { return -(GIG_THREAD_BASE + jobId); }

    public static long stayThreadId(Long bookingId) { return -(STAY_THREAD_BASE + bookingId); }

    /** Merchant-delivery order threads (client + rider) sit below the stay range. */
    public static final long DELIVERY_THREAD_BASE = 3_000_000_000L;

    public static long deliveryThreadId(Long orderId) { return -(DELIVERY_THREAD_BASE + orderId); }

    /** Order threads between the client and the store sit below the delivery range. */
    public static final long STORE_THREAD_BASE = 4_000_000_000L;

    public static long storeThreadId(Long orderId) { return -(STORE_THREAD_BASE + orderId); }

    public static boolean isStoreThread(Long threadId) {
        return threadId != null && threadId <= -STORE_THREAD_BASE && threadId > -PICKUP_THREAD_BASE;
    }

    /** Order threads between the rider and the store sit below the client's store range. */
    public static final long PICKUP_THREAD_BASE = 5_000_000_000L;

    public static long pickupThreadId(Long orderId) { return -(PICKUP_THREAD_BASE + orderId); }

    public static boolean isPickupThread(Long threadId) {
        return threadId != null && threadId <= -PICKUP_THREAD_BASE;
    }

    /** The order behind any of its three chats, or null for another kind of thread. */
    public static Long orderIdOf(long threadId) {
        if (isDeliveryThread(threadId)) return -threadId - DELIVERY_THREAD_BASE;
        if (isStoreThread(threadId)) return -threadId - STORE_THREAD_BASE;
        return isPickupThread(threadId) ? -threadId - PICKUP_THREAD_BASE : null;
    }

    public static boolean isStayThread(Long threadId) {
        return threadId != null && threadId <= -STAY_THREAD_BASE && threadId > -DELIVERY_THREAD_BASE;
    }

    public static boolean isDeliveryThread(Long threadId) {
        return threadId != null && threadId <= -DELIVERY_THREAD_BASE && threadId > -STORE_THREAD_BASE;
    }

    public static boolean isGigThread(Long threadId) {
        return threadId != null && threadId <= -GIG_THREAD_BASE && threadId > -STAY_THREAD_BASE;
    }

    private final ChatMessageRepository msgRepo;
    private final ObjectMapper objectMapper;
    private final NotificationService notifications;
    private final BusinessStaffService staff;

    /** A service provider's staff get a copy of the booking alerts the provider gets. */
    private void alertProviderStaff(Application a, User actor, NotificationType type, String title, String body, String key) {
        JobPost job = a.getJob();
        if (job == null || job.getSourceType() != GigSourceType.SERVICE) return;
        staff.alertStaff(BusinessKind.SERVICE, job.getTargetProviderId(), actor, type, title, body, key);
    }

    @Transactional
    public void postReportNotice(Report report, String reporterRole) {
        if (report.getApplication() == null) return; // no thread to post into
        JobPost job = report.getJob();
        User target = report.getTargetUser();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("reportId", report.getId());
        data.put("jobId", jobId(job));
        data.put("jobTitle", job != null ? job.getTitle() : null);
        data.put("reporterId", id(report.getReporter()));
        data.put("targetUserId", id(target));
        data.put("reporterRole", reporterRole);
        data.put("status", report.getStatus() != null ? report.getStatus().name() : "PENDING");
        data.put("appealDeadline", report.getAppealDeadline() != null ? report.getAppealDeadline().toString() : null);
        data.put("reason", report.getReason());
        // The note is for the admin only: the reported person reads this thread too.

        String body = "Report filed: " + (report.getReason() == null ? "No-show reported" : report.getReason())
            + ". The reported party has 24 hours to answer. Then an admin decides.";
        save(-report.getId(), body, MessageType.REPORT, data);
        notifications.notify(target, report.getReporter(), NotificationType.REPORT, "You were reported", body,
            reportLink(report), "report:" + report.getId());
    }

    @Transactional
    public void postAppealNotice(Appeal appeal, Report report) {
        if (report.getApplication() == null) return;
        JobPost job = report.getJob();
        User appellant = appeal.getAppellant();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("appealId", appeal.getId());
        data.put("reportId", report.getId());
        data.put("jobId", jobId(job));
        data.put("jobTitle", job != null ? job.getTitle() : null);
        data.put("appellantId", id(appellant));
        data.put("status", appeal.getStatus() != null ? appeal.getStatus().name() : "PENDING");
        data.put("reason", appeal.getReason());
        data.put("evidenceCount", appeal.getEvidence() != null ? appeal.getEvidence().size() : 0);

        String role = id(appellant) != null && id(appellant).equals(id(poster(job))) ? "the client" : "the gigster";
        String body = "Appeal submitted by " + role + " — Under Review.";
        save(-report.getId(), body, MessageType.APPEAL, data);
        User other = id(appellant) != null && id(appellant).equals(id(report.getReporter()))
            ? report.getTargetUser() : report.getReporter();
        notifications.notify(other, appellant, NotificationType.REPORT, "Appeal submitted", body,
            reportLink(report), "appeal:" + appeal.getId());
    }

    @Transactional
    public void postReportOutcome(Report report) {
        String status = report.getStatus() != null ? report.getStatus().name() : "RESOLVED";
        String eventKey = "report-outcome:" + report.getId() + ":" + status;
        JobPost job = report.getJob();
        String jobTitle = job != null ? job.getTitle() : "the gig";

        if (report.getType() == ReportType.CHAT_REPORT) {
            // Only the reporter hears back: the reported user was never told and must not learn who reported them.
            Long thread = report.getChatThreadId() != null ? report.getChatThreadId() : report.getApplication().getId();
            String about = "STAY_BOOKING".equals(report.getTargetKind()) ? "Stay #" + report.getTargetId()
                : "MERCHANT_ORDER".equals(report.getTargetKind()) ? "Order #" + report.getTargetId() : jobTitle;
            String chatBody = "REJECTED".equals(status)
                ? "We reviewed your chat report about '" + about + "' and found no violation."
                : "We reviewed your chat report about '" + about + "' and took action. Thanks for letting us know.";
            notifications.notify(report.getReporter(), null, NotificationType.REPORT, "Chat report reviewed", chatBody,
                "/messages/" + thread, eventKey);
            return;
        }
        if (report.getApplication() == null) return; // no report thread for the link to open

        String body;
        if ("REJECTED".equals(status)) {
            body = "Admin decision on Report #" + report.getId() + " for '" + jobTitle
                + "': The report was not accepted. Nothing changes for the reported person.";
        } else {
            body = "Admin decision on Report #" + report.getId() + " for '" + jobTitle
                + "': The report was confirmed. It counts against the reported person for 6 months.";
        }
        // Idempotent: notify dedupes on the eventKey per user, so repeated clicks never double-notify.
        notifications.notify(report.getReporter(), null, NotificationType.REPORT, "Report decision", body, reportLink(report), eventKey);
        notifications.notify(report.getTargetUser(), null, NotificationType.REPORT, "Report decision", body, reportLink(report), eventKey);
    }

    @Transactional
    public void postInvitationNotice(Long threadId, Long jobId, User poster, User gigster, String jobTitle) {
        String body = fullName(poster) + " invited you to apply for \"" + jobTitle + "\". Open the gig to accept or decline.";
        notifications.notify(gigster, poster, NotificationType.APPLICATION, "Gig invitation", body,
            "/jobs/" + jobId, "invitation:" + threadId);
    }

    @Transactional
    public void postOfferNotice(Application application) {
        Long threadId = application.getId();
        JobPost job = application.getJob();
        User poster = poster(job);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("eventKey", "offer:" + threadId);
        data.put("applicationId", threadId);
        data.put("jobId", jobId(job));
        data.put("jobTitle", jobTitle(job));
        data.put("posterId", id(poster));
        // Quote the agreed price; the budget itself only moves when the gigster accepts.
        Double amount = application.getQuoteAmount() != null ? application.getQuoteAmount() : job != null ? job.getAmount() : null;
        String price = amount != null ? " at " + peso(amount) : "";
        saveMarker(threadId, priced("Offer: ", amount, "Offer"), data);
        notifications.notify(application.getApplicant(), poster, NotificationType.OFFER, "New offer",
            fullName(poster) + " offered you \"" + jobTitle(job) + "\"" + price + ". Open the gig to accept or decline.",
            "/jobs/" + jobId(job), "offer:" + threadId);
    }

    @Transactional
    public void postDirectServiceRequestNotice(Application application) {
        Long threadId = application.getId();
        User client = poster(application.getJob());
        String body = fullName(client) + " requested your service for \"" + jobTitle(application.getJob())
            + "\". Open it to accept or decline.";
        // Gigster bookings land under Gigsters → Requests; service bookings under Services → Requests.
        boolean gigsterBooking = application.getJob() != null && application.getJob().getTargetGigsterId() != null;
        notifications.notify(application.getApplicant(), client, NotificationType.SERVICE, "Service request", body,
            gigsterBooking ? "/explore?tab=gigsters&pill=incoming" : "/my-gigs?tab=direct", "direct-service-request:" + threadId);
        alertProviderStaff(application, client, NotificationType.SERVICE, "Service request", body, "direct-service-request:" + threadId);
    }

    @Transactional
    public void postApplicationNotice(Application application) {
        Long threadId = application.getId();
        User gigster = application.getApplicant();
        String body = fullName(gigster) + " applied to \"" + jobTitle(application.getJob()) + "\".";
        // Not /messages: the poster can't open the chat until screening is unlocked.
        notifications.notify(poster(application.getJob()), gigster, NotificationType.APPLICATION, "New application", body,
            "/my-gigs?gig=" + jobId(application.getJob()), "application:" + threadId);
    }

    /** The gigster confirmed the poster's hire offer. */
    @Transactional
    public void postOfferAcceptedNotice(Application application) {
        postAcceptedNotice(application, "offer");
    }

    @Transactional
    public void postInvitationAcceptedNotice(Application application) {
        postAcceptedNotice(application, "invitation");
    }

    /** The provider accepted a service booking, which hires them. */
    @Transactional
    public void postBookingAcceptedNotice(Application application) {
        postAcceptedNotice(application, "booking");
    }

    /** Tells the other side the gig is done. */
    @Transactional
    public void postGigCompletedNotice(Application application, User actor) {
        JobPost job = application.getJob();
        User poster = poster(job);
        User to = Objects.equals(id(actor), id(poster)) ? application.getApplicant() : poster;
        notifications.notify(to, actor, NotificationType.GIG, "Gig completed",
            fullName(actor) + " marked \"" + jobTitle(job) + "\" as completed. Open it to leave a rating.",
            "/jobs/" + jobId(job), "gig-completed:" + application.getId());
        if (to != poster) alertProviderStaff(application, actor, NotificationType.GIG, "Booking completed",
            fullName(actor) + " marked \"" + jobTitle(job) + "\" as completed.", "gig-completed:" + application.getId());
    }

    /** The worker says the work is done: the client can complete it now, object, or wait 24 hours. */
    @Transactional
    public void postWorkerDoneNotice(Application application, User actor) {
        JobPost job = application.getJob();
        Double hours = job.getHoursWorked();
        notifications.notify(poster(job), actor, NotificationType.GIG, "Work is done?",
            fullName(actor) + " says \"" + jobTitle(job) + "\" is done. If it is not, open it and tap Not finished yet within 24 hours."
                + (hours == null ? "" : " Hours worked: " + (hours % 1 == 0 ? String.valueOf(hours.longValue()) : hours.toString()) + "."),
            "/jobs/" + jobId(job), "gig-worker-done:" + application.getId() + ":" + job.getWorkerDoneAt());
    }

    /** Someone else was hired for the gig this person applied to. */
    @Transactional
    public void postNotChosenNotice(Application application) {
        JobPost job = application.getJob();
        notifications.notify(application.getApplicant(), null, NotificationType.APPLICATION, "Not chosen this time",
            "The client chose someone else for \"" + jobTitle(job) + "\".", "/my-gigs?tab=applied", "not-chosen:" + application.getId());
    }

    /** A direct booking stayed without an answer; either side may have been the one to answer. */
    @Transactional
    public void postBookingUnanswered(JobPost job, java.util.List<Application> applications) {
        String body = "\"" + jobTitle(job) + "\" was closed because it was not answered for 24 hours.";
        String key = "booking-unanswered:" + jobId(job);
        notifications.notify(poster(job), null, NotificationType.GIG, "Booking closed", body + " You can book someone else.", "/jobs/" + jobId(job), key);
        for (Application a : applications) {
            if (a.getStatus() == ApplicationStatus.REJECTED || a.getStatus() == ApplicationStatus.CANCELLED) continue;
            notifications.notify(a.getApplicant(), null, NotificationType.GIG, "Booking closed", body, "/jobs/" + jobId(job), key);
            alertProviderStaff(a, null, NotificationType.GIG, "Booking closed", body, key);
        }
    }

    /** Someone was hired but the arrival code was never used. */
    @Transactional
    public void postNeverArrivedNotice(Application application) {
        JobPost job = application.getJob();
        String body = "\"" + jobTitle(job) + "\" was closed because the arrival code was never used. If the other person did not come, open it to report them.";
        String key = "never-arrived:" + application.getId();
        notifications.notify(poster(job), null, NotificationType.GIG, "Gig closed", body, "/jobs/" + jobId(job), key);
        notifications.notify(application.getApplicant(), null, NotificationType.GIG, "Gig closed", body, "/jobs/" + jobId(job), key);
        alertProviderStaff(application, null, NotificationType.GIG, "Booking closed", body, key);
    }

    /** Nobody closed it for 3 days after the arrival, or the client did not object for 24 hours after the worker said it is done. */
    @Transactional
    public void postGigAutoCompletedNotice(Application application, boolean workerDone, boolean saidHappened) {
        JobPost job = application.getJob();
        String body = "\"" + jobTitle(job) + "\" was closed as completed because "
            + (saidHappened ? "one of you said it happened and the other did not say no within 24 hours."
                : workerDone ? "the client did not object for 24 hours." : "nobody closed it for 3 days.") + " Open it to leave a rating.";
        String key = "gig-completed:" + application.getId();
        notifications.notify(poster(job), null, NotificationType.GIG, "Gig completed", body, "/jobs/" + jobId(job), key);
        notifications.notify(application.getApplicant(), null, NotificationType.GIG, "Gig completed", body, "/jobs/" + jobId(job), key);
        alertProviderStaff(application, null, NotificationType.GIG, "Booking completed", body, key);
    }

    /** Nobody used the arrival code. The count is in the key: the second question is a new one. */
    @Transactional
    public void postDidItHappen(Application a) {
        JobPost job = a.getJob();
        String body = "The arrival code for \"" + jobTitle(job) + "\" was never used. Open the gig and tell us: did it happen?";
        toBoth(a, "Did this gig happen?", body, "gig-happened:" + a.getId() + ":" + job.getHappenedAskedAt());
    }

    @Transactional
    public void postSaidItHappened(Application a, User by, boolean client) {
        JobPost job = a.getJob();
        String body = fullName(by) + " says \"" + jobTitle(job) + "\" happened. If it did not, open it and tap No within 24 hours. After that it counts as completed.";
        String key = "gig-said-happened:" + a.getId() + ":" + job.getSaidHappenedAt();
        notifications.notify(client ? a.getApplicant() : poster(job), by, NotificationType.GIG, "Did this gig happen?", body, "/jobs/" + jobId(job), key);
        if (client) alertProviderStaff(a, by, NotificationType.GIG, "Did this gig happen?", body, key);
    }

    @Transactional
    public void postHappenedDispute(Application a) {
        toBoth(a, "Admin is checking this gig", "You two gave different answers about \"" + jobTitle(a.getJob()) + "\". Admin was told and will decide.",
            "gig-dispute:" + a.getId() + ":" + a.getJob().getFlaggedAt());
    }

    @Transactional
    public void postWriteHours(Application a) {
        toBoth(a, "Write the hours", "\"" + jobTitle(a.getJob()) + "\" is paid by the hour and nobody wrote the hours yet. Open it and write them. After 24 hours admin decides.",
            "gig-hours:" + a.getId() + ":" + a.getJob().getHoursAskedAt());
    }

    @Transactional
    public void postHoursCheck(Application a) {
        toBoth(a, "Admin is checking the hours", "The hours of \"" + jobTitle(a.getJob()) + "\" are missing or not agreed. Admin was told and will decide.",
            "gig-hours-check:" + a.getId() + ":" + a.getJob().getFlaggedAt());
    }

    /** Both gigs stay; the worker decides if they can do them. */
    @Transactional
    public void postGigsCloseTogether(Application hired, JobPost other) {
        JobPost job = hired.getJob();
        notifications.notify(hired.getApplicant(), null, NotificationType.GIG, "Two gigs close together",
            "\"" + jobTitle(job) + "\" and \"" + jobTitle(other) + "\" start within 2 hours of each other. If you can't do both, tell a client now.",
            "/jobs/" + jobId(job), "gigs-close:" + hired.getId() + ":" + other.getId());
    }

    @Transactional
    public void postAdminSettledGig(Application a, String body) {
        toBoth(a, "Admin checked your gig", body, "gig-settled:" + a.getId() + ":" + ManilaTime.now());
    }

    @Transactional
    public void postAdminCancelledGig(JobPost job, String reason) {
        notifications.notify(poster(job), null, NotificationType.GIG, "Gig cancelled", "\"" + jobTitle(job) + "\" was cancelled. Reason: " + reason,
            "/jobs/" + jobId(job), "gig-cancelled-poster:" + jobId(job));
    }

    private void toBoth(Application a, String title, String body, String key) {
        String link = "/jobs/" + jobId(a.getJob());
        notifications.notify(poster(a.getJob()), null, NotificationType.GIG, title, body, link, key);
        notifications.notify(a.getApplicant(), null, NotificationType.GIG, title, body, link, key);
        alertProviderStaff(a, null, NotificationType.GIG, title, body, key);
    }

    @Transactional
    public void postAdminSettledStay(StayBooking b, String body) {
        String link = "/messages/" + stayThreadId(b.getId()), key = "stay-settled:" + b.getId();
        notifications.notify(b.getGuest(), null, NotificationType.STAY, "Admin checked your stay", body, link, key);
        notifications.notify(b.getProperty().getOwner(), null, NotificationType.STAY, "Admin checked your stay", body, link, key);
    }

    /** Check-out passed and the guest's code was never used. */
    @Transactional
    public void postDidGuestStay(StayBooking b, int fee, boolean last) {
        Property p = b.getProperty();
        String body = fullName(b.getGuest()) + "'s check-in code for stay #" + b.getId() + " was never used. Open your stays and tell us: did the guest stay?"
            + (last ? " If you don't answer by tomorrow, we count this as yes and charge the fee of " + fee + " GigCoins." : "");
        String key = "stay-asked:" + b.getId() + ":" + b.getCheckInAsks();
        notifications.notify(p.getOwner(), b.getGuest(), NotificationType.STAY, "Did your guest stay?", body, "/explore?tab=properties&pill=incoming", key);
        staff.alertStaff(BusinessKind.PROPERTY, p.getId(), b.getGuest(), NotificationType.STAY, "Did your guest stay?", body, key);
    }

    @Transactional
    public void postNotFinishedNotice(Application application) {
        JobPost job = application.getJob();
        String body = fullName(poster(job)) + " says \"" + jobTitle(job) + "\" is not finished yet."
            + (job.getFlaggedAt() == null ? "" : " This is the third time, so admin will decide.");
        String key = "gig-not-finished:" + application.getId() + ":" + job.getNotFinishedAt();
        notifications.notify(application.getApplicant(), poster(job), NotificationType.GIG, "Work not finished", body, "/jobs/" + jobId(job), key);
        alertProviderStaff(application, poster(job), NotificationType.GIG, "Work not finished", body, key);
    }

    /** The client changed the price or the time of a gig people already applied to. */
    @Transactional
    public void postGigChangedNotice(Application application, String what) {
        if (application.getStatus() == ApplicationStatus.REJECTED || application.getStatus() == ApplicationStatus.CANCELLED) return;
        JobPost job = application.getJob();
        String body = "\"" + jobTitle(job) + "\" changed. " + what;
        String key = "gig-changed:" + application.getId() + ":" + job.getUpdatedAt();
        notifications.notify(application.getApplicant(), poster(job), NotificationType.GIG, "Gig changed", body, "/jobs/" + jobId(job), key);
        alertProviderStaff(application, poster(job), NotificationType.GIG, "Booking changed", body, key);
    }

    /** The provider or gigster declined a direct booking, which closed it; refund is what went back to the client. */
    @Transactional
    public void postBookingDeclinedNotice(Application application, int refund) {
        JobPost job = application.getJob();
        notifications.notify(poster(job), application.getApplicant(), NotificationType.OFFER, "Booking declined",
            fullName(application.getApplicant()) + " declined your booking for \"" + jobTitle(job)
                + "\"." + (refund > 0 ? " Your " + refund + " GigCoins are back in your balance." : " You can book someone else."),
            "/explore?tab=" + (job != null && job.getTargetGigsterId() != null ? "gigsters" : "services") + "&pill=mine", "booking-declined:" + application.getId());
    }

    private void postAcceptedNotice(Application application, String what) {
        Long threadId = application.getId();
        User gigster = application.getApplicant();
        JobPost job = application.getJob();
        String gigsterName = fullName(gigster);
        // Keyed on what: an invitation accept and the later hire-offer accept are distinct events.
        String eventKey = what + "-accepted:" + threadId;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("eventKey", eventKey);
        data.put("applicationId", threadId);
        data.put("jobId", jobId(job));
        data.put("jobTitle", jobTitle(job));
        data.put("gigsterId", id(gigster));
        data.put("gigsterName", gigsterName);
        saveMarker(threadId, "Accepted", data);
        notifications.notify(poster(job), gigster, NotificationType.OFFER, what.substring(0, 1).toUpperCase() + what.substring(1) + " accepted",
            gigsterName + " accepted your " + what + " for \"" + jobTitle(job) + "\"." + ("invitation".equals(what) ? "" : SHOW_CODE), "/messages/" + threadId, eventKey);
    }

    /** A new price is on the table: tells the other side it is their turn. */
    @Transactional
    public void postCounterOfferNotice(Application application) {
        Long threadId = application.getId();
        JobPost job = application.getJob();
        boolean fromPoster = application.getOfferBy() == OfferEntry.Party.POSTER;
        User sender = fromPoster ? poster(job) : application.getApplicant();
        User receiver = fromPoster ? application.getApplicant() : poster(job);
        // Offer id in the key: every counteroffer is its own event, not a duplicate.
        String eventKey = "counter-offer:" + threadId + ":" + application.activeOfferId();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("eventKey", eventKey);
        data.put("applicationId", threadId);
        data.put("jobId", jobId(job));
        data.put("jobTitle", jobTitle(job));
        data.put("amount", application.getQuoteAmount());
        data.put("offerBy", String.valueOf(application.getOfferBy()));
        saveMarker(threadId, priced("Counteroffer: ", application.getQuoteAmount(), "Counteroffer"), data);
        notifications.notify(receiver, sender, NotificationType.OFFER, "Counteroffer received",
            fullName(sender) + " sent a counteroffer of " + peso(application.getQuoteAmount()) + " for \""
                + jobTitle(job) + "\". Open it to accept, counter or decline.",
            counterOfferLink(job, fromPoster), eventKey);
    }

    /** The list where the receiver of a counteroffer finds its Accept and Counter buttons. */
    private static String counterOfferLink(JobPost job, boolean toApplicant) {
        if (job != null && job.getTargetGigsterId() != null) {
            return "/explore?tab=gigsters&pill=" + (toApplicant ? "incoming" : "mine");
        }
        return toApplicant ? "/my-gigs?tab=applied" : "/my-gigs?gig=" + jobId(job);
    }

    /** The gigster accepted the poster's counteroffer, which hires them at that price. */
    @Transactional
    public void postCounterOfferAcceptedNotice(Application application) {
        Long threadId = application.getId();
        JobPost job = application.getJob();
        String eventKey = "counter-offer-accepted:" + threadId;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("eventKey", eventKey);
        data.put("applicationId", threadId);
        data.put("jobId", jobId(job));
        data.put("jobTitle", jobTitle(job));
        data.put("amount", application.getQuoteAmount());
        saveMarker(threadId, priced("Accepted at ", application.getQuoteAmount(), "Accepted"), data);
        notifications.notify(poster(job), application.getApplicant(), NotificationType.OFFER, "Counteroffer accepted",
            fullName(application.getApplicant()) + " accepted your counteroffer of " + peso(application.getQuoteAmount())
                + " for \"" + jobTitle(job) + "\"." + SHOW_CODE,
            "/messages/" + threadId, eventKey);
    }

    private static String peso(Double amount) {
        return amount == null ? "" : "₱" + String.format("%,.0f", amount);
    }

    /** Marker text with the price, or the bare fallback when there is no amount. */
    private static String priced(String prefix, Double amount, String fallback) {
        return amount == null ? fallback : prefix + peso(amount);
    }

    /** The gigster dropped an offer that carried an agreed price, so the client's budget was restored. */
    @Transactional
    public void postOfferEndedNotice(Application application, boolean declined) {
        Long threadId = application.getId();
        User gigster = application.getApplicant();
        JobPost job = application.getJob();
        String eventKey = "offer-ended:" + threadId + (declined ? ":declined" : ":withdrawn");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("eventKey", eventKey);
        data.put("applicationId", threadId);
        data.put("jobId", jobId(job));
        data.put("jobTitle", jobTitle(job));
        data.put("gigsterId", id(gigster));
        String price = job != null && job.getAmount() != null ? " Your budget is back to " + peso(job.getAmount()) + "." : "";
        String body = fullName(gigster)
            + (declined ? " declined your offer for \"" : " withdrew their application for \"")
            + jobTitle(job) + "\"." + price;
        saveMarker(threadId, declined ? "Offer declined" : "Withdrew", data);
        notifications.notify(poster(job), gigster, NotificationType.OFFER, declined ? "Offer declined" : "Application withdrawn",
            body, "/messages/" + threadId, eventKey);
    }

    @Transactional
    public void postWithdrawalNotice(Long threadId, User gigster, User poster, String jobTitle, String reason) {
        String eventKey = "withdrawal:" + threadId;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("eventKey", eventKey);
        data.put("gigsterId", id(gigster));
        data.put("gigsterName", fullName(gigster));
        data.put("jobTitle", jobTitle);
        saveMarker(threadId, "Withdrew", data);
        notifications.notify(poster, gigster, NotificationType.APPLICATION, "Gigster withdrew",
            fullName(gigster) + " withdrew from \"" + jobTitle + "\"." + (reason.isEmpty() ? "" : " Reason: " + reason), "/messages/" + threadId, eventKey);
    }

    /** Tells the poster a gig was closed because its scheduled time passed (works with no applicants). */
    @Transactional
    public void postGigExpiredNoticeToPoster(JobPost job) {
        notifications.notify(job.getPoster(), null, NotificationType.GIG, "Gig closed",
            "\"" + job.getTitle() + "\" was closed because its scheduled time has passed.",
            "/jobs/" + job.getId(), "gig-expired-poster:" + job.getId());
    }

    /** Asks the poster of a gig without a date if it is still needed. The time is in the key, so it can be asked again later. */
    public void postStillNeeded(JobPost job) {
        notifications.notify(job.getPoster(), null, NotificationType.GIG, "Still need help?",
            "\"" + job.getTitle() + "\" is still open. Open it and tap Yes to keep it open. It closes in 24 hours if you do not answer.",
            "/jobs/" + job.getId(), "still-needed:" + job.getId() + ":" + job.getStillOpenAskedAt());
    }

    public void postNoApplicants(JobPost job) {
        notifications.notify(job.getPoster(), null, NotificationType.GIG, "No applicants yet",
            "Nobody has applied to \"" + job.getTitle() + "\" yet. Open it to raise the pay or invite gigsters.",
            "/jobs/" + job.getId(), "no-applicants:" + job.getId());
    }

    public void postGigUnansweredClosed(JobPost job, java.util.List<Application> applications) {
        notifications.notify(job.getPoster(), null, NotificationType.GIG, "Gig closed",
            "\"" + job.getTitle() + "\" was closed because you did not say you still need help. Open it and tap Post again if you do.",
            "/jobs/" + job.getId(), "gig-unanswered-poster:" + job.getId());
        for (Application a : applications) {
            if (a.getStatus() == ApplicationStatus.REJECTED || a.getStatus() == ApplicationStatus.CANCELLED) continue;
            notifications.notify(a.getApplicant(), null, NotificationType.GIG, "Gig closed",
                "\"" + jobTitle(job) + "\" was closed because the client did not answer.",
                "/jobs/" + jobId(job), "gig-unanswered:" + a.getId());
        }
    }

    /** Tells an applicant the gig was closed because its scheduled time passed. */
    @Transactional
    public void postGigExpiredNotice(Application application) {
        JobPost job = application.getJob();
        notifications.notify(application.getApplicant(), null, NotificationType.GIG, "Gig closed",
            "\"" + jobTitle(job) + "\" was closed because its scheduled time has passed.",
            "/jobs/" + jobId(job), "gig-expired:" + application.getId());
    }

    /** Tells an applicant still in play that the gig was cancelled, so a hired gigster does not travel to it. */
    @Transactional
    public void postGigCancelledNotice(Application application, String reason) {
        if (application.getStatus() == ApplicationStatus.REJECTED || application.getStatus() == ApplicationStatus.CANCELLED) return;
        JobPost job = application.getJob();
        String body = "\"" + jobTitle(job) + "\" was cancelled." + (reason.isEmpty() ? "" : " Reason: " + reason);
        notifications.notify(application.getApplicant(), null, NotificationType.GIG, "Gig cancelled", body,
            "/jobs/" + jobId(job), "gig-cancelled:" + application.getId());
        alertProviderStaff(application, null, NotificationType.GIG, "Booking cancelled",
            body, "gig-cancelled:" + application.getId());
    }

    /** Stay update for {@code recipient}; null notifies both the guest and the property owner. */
    @Transactional
    public void postStayNotice(StayBooking booking, String body, User recipient) {
        StayStatus status = booking.getStatus();
        boolean toGuest = recipient != null && booking.getGuest() != null && recipient.getId().equals(booking.getGuest().getId());
        String title = status == null ? "Stay update" : switch (status) {
            case PENDING -> toGuest ? "Stay price update" : "New booking request";
            case AWAITING_PAYMENT -> "Stay downpayment";
            case CONFIRMED -> "Stay confirmed";
            case CANCELLED -> "Stay cancelled";
            case CHECKED_IN -> "Checked in";
            case NO_SHOW -> "Marked as no-show";
            case COMPLETED -> "Stay completed";
        };
        // A pending or unpaid stay waits for an answer: open the list that has the buttons, not the chat.
        String link = (status == StayStatus.PENDING || status == StayStatus.AWAITING_PAYMENT) && recipient != null
            ? "/explore?tab=properties&pill=" + (toGuest ? "mine" : "incoming")
            : "/messages/" + stayThreadId(booking.getId());
        // Status in the key: each notice follows a status change, so one booking's events never collide.
        // A counter keeps the stay PENDING, so its round keeps each counter notice from deduping against the last.
        String eventKey = "stay:" + booking.getId() + ":" + status
            + (status == StayStatus.AWAITING_PAYMENT ? ":d" + booking.getDownpaymentRound() : "")
            + (booking.getCounterParty() == null ? "" : ":c" + booking.getCounterRound());
        if (!toGuest && booking.getProperty() != null) {
            staff.alertStaff(BusinessKind.PROPERTY, booking.getProperty().getId(), booking.getGuest(), NotificationType.STAY, title, body, eventKey);
        }
        if (recipient != null) {
            notifications.notify(recipient, toGuest ? null : booking.getGuest(), NotificationType.STAY, title, body, link, eventKey);
            return;
        }
        notifications.notify(booking.getGuest(), null, NotificationType.STAY, title, body, link, eventKey);
        notifications.notify(booking.getProperty() != null ? booking.getProperty().getOwner() : null,
            booking.getGuest(), NotificationType.STAY, title, body, link, eventKey);
    }

    private void save(Long threadId, String body, MessageType type, Map<String, Object> data) {
        String jsonData;
        try {
            jsonData = objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "Could not create chat notification", e);
        }
        ChatMessage msg = ChatMessage.builder()
            .threadId(threadId)
            .sender(null)
            .body(body)
            .type(type.name().toLowerCase())
            .data(jsonData)
            .createdAt(ManilaTime.now())
            .build();
        msgRepo.save(msg);
    }

    /** One-line chat marker, written once per eventKey. */
    private void saveMarker(Long threadId, String body, Map<String, Object> data) {
        String eventKey = (String) data.get("eventKey");
        if (msgRepo.existsByThreadIdAndTypeAndDataContaining(
                threadId, MessageType.MARKER.name().toLowerCase(), "\"eventKey\":\"" + eventKey + "\"")) {
            return;
        }
        save(threadId, body, MessageType.MARKER, data);
    }

    private static String reportLink(Report report) { return "/messages/-" + report.getId(); }

    private static User poster(JobPost job) { return job != null ? job.getPoster() : null; }

    private static Long jobId(JobPost job) { return job != null ? job.getId() : null; }

    private static String jobTitle(JobPost job) { return job != null ? job.getTitle() : ""; }

    private static Long id(User user) { return user != null ? user.getId() : null; }

    private static String fullName(User user) {
        if (user == null) return "";
        String first = user.getFirstName() != null ? user.getFirstName() : "";
        String last = user.getLastName() != null ? user.getLastName() : "";
        return (first + " " + last).trim();
    }
}
