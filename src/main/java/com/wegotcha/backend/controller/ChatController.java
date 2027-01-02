package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ReportService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
public class ChatController {
    private final ChatMessageRepository msgRepo;
    private final ApplicationRepository appRepo;
    private final JobPostRepository jobRepo;
    private final ReportRepository reportRepo;
    private final AppealRepository appealRepo;
    private final CurrentUser currentUser;
    private final ReportService reportService;
    private final ObjectMapper objectMapper;
    private final StayBookingRepository stayRepo;
    private final com.wegotcha.backend.service.ApplicationAccessService accessService;
    private final org.springframework.context.ApplicationEventPublisher publisher;
    private final com.wegotcha.backend.service.BlockService blockService;
    private final com.wegotcha.backend.service.OrderChatService orderChat;
    private final com.wegotcha.backend.service.BusinessStaffService staff;
    private final com.wegotcha.backend.service.ChatPhotoService photos;

    @GetMapping("/threads")
    public List<ChatThreadDTO> threads() {
        User u = currentUser.requireNonAdmin();
        List<ChatThreadDTO> threads = new ArrayList<>();

        for (Application a : appRepo.findByApplicantIdOrJobPosterId(u.getId(), u.getId())) {
            if (a.getJob() == null || a.getApplicant() == null || a.getJob().getPoster() == null) continue;
            if (isScreeningLockedForPoster(a.getJob(), u)) continue;
            addIfPresent(threads, appThread(a, u, true));
        }

        // Report/Appeal system threads (negative IDs); never auto-closed.
        for (Report r : reportRepo.findByReporterIdOrTargetUserId(u.getId(), u.getId())) {
            boolean exists = threads.stream().anyMatch(t -> t.getId() != null && t.getId().equals(-r.getId()));
            if (!exists) addIfPresent(threads, reportThread(r, u));
        }

        // Stay threads: a booking's own conversation, shown to the guest and the property owner
        // shortcut: only the 100 most recent stays get a thread (last message/unread are still per-thread queries);
        // add paging or a grouped query if a user legitimately has more.
        org.springframework.data.domain.Pageable recent = org.springframework.data.domain.PageRequest.of(0, 100);
        List<StayBooking> stays = new ArrayList<>(stayRepo.findByGuestIdOrderByCheckInDesc(u.getId(), recent));
        stays.addAll(stayRepo.findByPropertyOwnerIdOrderByCheckInDesc(u.getId(), recent));
        stays.sort(java.util.Comparator.comparing(StayBooking::getCheckIn).reversed());
        if (stays.size() > 100) stays = new ArrayList<>(stays.subList(0, 100));
        for (StayBooking b : stays) addIfPresent(threads, stayThread(b, u, true));

        // Customers of the places this person works at, seen from the owner's side
        org.springframework.data.domain.Pageable newest = org.springframework.data.domain.PageRequest.of(0, 100);
        for (Long id : staff.workplaces(u, BusinessKind.SERVICE)) {
            for (Application a : appRepo.findByJobSourceTypeAndJobTargetProviderIdOrderByIdDesc(GigSourceType.SERVICE, id, newest)) {
                if (!a.getJob().getPoster().getId().equals(u.getId())) addIfPresent(threads, asStaff(appThread(a, a.getApplicant(), true)));
            }
        }
        for (Long id : staff.workplaces(u, BusinessKind.PROPERTY)) {
            for (StayBooking b : stayRepo.findByPropertyIdOrderByCheckInDesc(id).stream().limit(100).toList()) {
                if (!b.getGuest().getId().equals(u.getId())) addIfPresent(threads, asStaff(stayThread(b, b.getProperty().getOwner(), true)));
            }
        }

        for (Long id : staff.workplaces(u, BusinessKind.MERCHANT)) {
            for (com.wegotcha.backend.service.OrderChatService.OrderThread ot : orderChat.forStore(id)) {
                if (!ot.client().getId().equals(u.getId())) addIfPresent(threads, asStaff(orderThread(ot, ot.partner(), true)));
            }
        }

        // Order threads: the client with their rider, the client with the store, and the rider with the store
        for (com.wegotcha.backend.service.OrderChatService.OrderThread ot : orderChat.forUser(u.getId())) {
            addIfPresent(threads, orderThread(ot, u, true));
        }

        // People who blocked each other do not see who is active.
        java.util.Set<Long> blocked = blockService.blockedEitherWay(u.getId());
        for (ChatThreadDTO t : threads) if (blocked.contains(t.getOtherUser().getId())) t.getOtherUser().setActiveMinutesAgo(null);

        // Newest activity first.
        threads.sort(java.util.Comparator.comparing(ChatThreadDTO::getUpdatedAt,
            java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())));
        return threads;
    }

    /** One thread the caller may see, closed or not, so a chat opened from a gig/stay/order page still loads. */
    @GetMapping("/threads/{threadId}")
    public ChatThreadDTO thread(@PathVariable Long threadId) {
        User u = currentUser.requireNonAdmin();
        Application application = requireParticipant(threadId, u);
        requireScreeningUnlockedForPoster(application, u);
        ChatThreadDTO t = null;
        User me = side(threadId, application, u);
        if (application != null) {
            t = appThread(application, me, false);
        } else if (isOrderThread(threadId)) {
            t = orderChat.find(threadId).map(ot -> orderThread(ot, me, false)).orElse(null);
        } else if (com.wegotcha.backend.service.ChatNotificationService.isStayThread(threadId)) {
            t = stayThread(stayRepo.findById(stayBookingId(threadId)).orElseThrow(), me, false);
        } else if (!com.wegotcha.backend.service.ChatNotificationService.isGigThread(threadId)) {
            t = reportThread(reportRepo.findById(-threadId).orElseThrow(), u);
        }
        if (t == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "Conversation not found");
        }
        if (blockService.isBlocked(u.getId(), t.getOtherUser().getId())) t.getOtherUser().setActiveMinutesAgo(null);
        return me == u ? t : asStaff(t);
    }

    private static void addIfPresent(List<ChatThreadDTO> out, ChatThreadDTO t) {
        if (t != null) out.add(t);
    }

    private static ChatThreadDTO asStaff(ChatThreadDTO t) {
        if (t != null) t.setAsStaff(true);
        return t;
    }

    private static long stayBookingId(long threadId) {
        return -threadId - com.wegotcha.backend.service.ChatNotificationService.STAY_THREAD_BASE;
    }

    private static LocalDateTime closedAt(LocalDateTime endedAt) {
        return com.wegotcha.backend.service.ChatClosure.closedAt(endedAt, ManilaTime.now());
    }

    private static UserSummaryDTO summary(User other) {
        UserSummaryDTO ou = new UserSummaryDTO();
        ou.setId(other.getId());
        ou.setFullName(((other.getFirstName() != null ? other.getFirstName() : "") + " "
            + (other.getLastName() != null ? other.getLastName() : "")).trim());
        ou.setAvatarUrl(other.getProfileImage());
        ou.setBarangay(other.getBarangay());
        ou.setCity(other.getCity());
        ou.setPhoneVerified(Boolean.TRUE.equals(other.getPhoneVerified()));
        ou.setIdVerified(other.getIdVerifiedAt() != null);
        ou.setRatingAverage(other.getRatingAverage() != null ? other.getRatingAverage() : 0.0);
        ou.setRatingCount(other.getRatingCount() != null ? other.getRatingCount() : 0);
        ou.setCompletedGigs(0);
        ou.setActiveMinutesAgo(com.wegotcha.backend.common.Presence.minutesAgo(other));
        return ou;
    }

    /** Null when unusable, or (skipClosed) when the thread already closed. */
    private ChatThreadDTO appThread(Application a, User u, boolean skipClosed) {
        JobPost j = a.getJob();
        if (j == null || a.getApplicant() == null || j.getPoster() == null) return null;
        User other = a.getApplicant().getId().equals(u.getId()) ? j.getPoster() : a.getApplicant();
        if (other == null) return null;
        LocalDateTime closedAt = closedAt(com.wegotcha.backend.service.ChatClosure.endedAt(a));
        if (skipClosed && closedAt != null) return null;
        ChatMessage last = latestVisible(a.getId());
        ChatThreadDTO t = new ChatThreadDTO();
        t.setId(a.getId());
        t.setJobId(j.getId());
        t.setJobTitle(j.getTitle());
        t.setJobStatus(j.getStatus());
        t.setApplicationId(a.getId());
        t.setApplicationStatus(a.getStatus());
        t.setPosterId(j.getPoster().getId());
        t.setServiceBooking(j.getTargetProviderId() != null || j.getTargetGigsterId() != null);
        t.setOtherUser(summary(other));
        t.setLastMessage(last != null ? last.getBody() : null);
        t.setLastMessageAt(last != null ? last.getCreatedAt() : null);
        t.setUnreadCount((int) msgRepo.countByThreadIdAndReadAtIsNullAndSenderIdNot(a.getId(), u.getId()));
        t.setUpdatedAt(last != null ? last.getCreatedAt() : a.getCreatedAt());
        t.setHasReportNotice(a.getReportId() != null);
        t.setHasConversation(msgRepo.hasConversation(a.getId()));
        t.setClosedAt(closedAt);
        return t;
    }

    /** Null for chat reports, which have no inbox thread. */
    private ChatThreadDTO reportThread(Report r, User u) {
        Application a = r.getApplication();
        if (r.getType() == ReportType.CHAT_REPORT || a == null) return null;
        if (a.getJob() == null || r.getReporter() == null || r.getTargetUser() == null || a.getJob().getPoster() == null) {
            return null;
        }
        JobPost j = a.getJob();
        User other = r.getReporter().getId().equals(u.getId()) ? r.getTargetUser() : r.getReporter();
        ChatMessage last = latestVisible(-r.getId());
        ChatThreadDTO t = new ChatThreadDTO();
        t.setId(-r.getId()); // Negative ID for report threads
        t.setJobId(j.getId());
        t.setJobTitle(j.getTitle());
        t.setJobStatus(j.getStatus());
        t.setApplicationId(a.getId());
        t.setApplicationStatus(a.getStatus());
        t.setPosterId(j.getPoster().getId());
        t.setServiceBooking(j.getTargetProviderId() != null || j.getTargetGigsterId() != null);
        t.setOtherUser(summary(other));
        t.setLastMessage(last != null ? last.getBody() : null);
        t.setLastMessageAt(last != null ? last.getCreatedAt() : null);
        t.setUnreadCount((int) msgRepo.countByThreadIdAndReadAtIsNullAndSenderIdNot(-r.getId(), u.getId()));
        t.setUpdatedAt(r.getReportedAt());
        t.setHasReportNotice(true);
        t.setHasConversation(true); // the report card holds the only Appeal button
        return t;
    }

    private ChatThreadDTO stayThread(StayBooking b, User u, boolean skipClosed) {
        LocalDateTime closedAt = closedAt(com.wegotcha.backend.service.ChatClosure.endedAt(b));
        if (skipClosed && closedAt != null) return null;
        long threadId = com.wegotcha.backend.service.ChatNotificationService.stayThreadId(b.getId());
        ChatMessage last = latestVisible(threadId);
        ChatThreadDTO t = new ChatThreadDTO();
        t.setId(threadId);
        t.setJobTitle(b.getProperty().getName() + " \u00B7 " + b.getCheckIn() + "\u2013" + b.getCheckOut());
        t.setPosterId(b.getProperty().getOwner().getId());
        t.setOtherUser(summary(b.getGuest().getId().equals(u.getId()) ? b.getProperty().getOwner() : b.getGuest()));
        t.setLastMessage(last != null ? last.getBody() : null);
        t.setLastMessageAt(last != null ? last.getCreatedAt() : null);
        t.setUnreadCount((int) msgRepo.countUnreadForUser(threadId, u.getId()));
        t.setUpdatedAt(last != null ? last.getCreatedAt() : b.getCreatedAt());
        t.setHasReportNotice(false);
        t.setHasConversation(msgRepo.hasConversation(threadId));
        t.setClosedAt(closedAt);
        return t;
    }

    private ChatThreadDTO orderThread(com.wegotcha.backend.service.OrderChatService.OrderThread ot, User u,
                                      boolean skipClosed) {
        User other = ot.other(u.getId());
        if (other == null) return null;
        LocalDateTime closedAt = closedAt(ot.endedAt());
        if (skipClosed && closedAt != null) return null;
        ChatMessage last = latestVisible(ot.threadId());
        ChatThreadDTO t = new ChatThreadDTO();
        t.setId(ot.threadId());
        t.setJobTitle(ot.title());
        t.setPosterId(ot.client().getId());
        t.setOtherUser(summary(other));
        t.setLastMessage(last != null ? last.getBody() : null);
        t.setLastMessageAt(last != null ? last.getCreatedAt() : null);
        t.setUnreadCount((int) msgRepo.countUnreadForUser(ot.threadId(), u.getId()));
        t.setUpdatedAt(last != null ? last.getCreatedAt() : ot.createdAt());
        t.setHasReportNotice(false);
        t.setHasConversation(msgRepo.hasConversation(ot.threadId()));
        t.setClosedAt(closedAt);
        return t;
    }

    // Newest non-system row, so previews never show a legacy automated sentence.
    private ChatMessage latestVisible(Long threadId) {
        List<ChatMessage> rows = msgRepo.findVisibleLatest(threadId, org.springframework.data.domain.PageRequest.of(0, 1));
        return rows.isEmpty() ? null : rows.get(0);
    }

    @GetMapping("/threads/{threadId}/messages")
    public List<ChatMessageDTO> messages(@PathVariable Long threadId, @RequestParam(required = false) Long afterId) {
        User user = currentUser.requireNonAdmin();
        Application application = requireParticipant(threadId, user);
        requireScreeningUnlockedForPoster(application, user);
        User me = side(threadId, application, user);
        org.springframework.data.domain.Pageable page = org.springframework.data.domain.PageRequest.of(0, 200);
        List<ChatMessage> list;
        if (afterId != null) {
            list = msgRepo.findVisibleAfter(threadId, afterId, page);
        } else {
            // Newest 200, reversed to chronological order, so long threads open at the latest message.
            list = new java.util.ArrayList<>(msgRepo.findVisibleLatest(threadId, page));
            java.util.Collections.reverse(list);
        }

        // For report/appeal system threads (negative id), overlay the live dispute/appeal
        // status onto each notification card so the UI reflects the latest admin decision.
        Report liveReport = threadId < 0 ? reportRepo.findById(-threadId).orElse(null) : null;
        Appeal liveAppeal = liveReport != null
            ? appealRepo.findByReportId(liveReport.getId()).orElse(null)
            : null;

        return list.stream().map(m -> {
            ChatMessageDTO d = new ChatMessageDTO();
            d.setId(m.getId()); 
            d.setThreadId(m.getThreadId()); 
            // Staff see the business's messages as their own side.
            d.setSenderId(m.getSender() == null ? 0L : m.getSender().getId().equals(me.getId()) ? user.getId() : m.getSender().getId());
            d.setBody(m.getBody()); 
            d.setCreatedAt(m.getCreatedAt()); 
            d.setReadAt(m.getReadAt()); 
            d.setType(m.getType() != null ? m.getType() : "text");
            d.setData(overlayLiveStatus(m, liveReport, liveAppeal));
            return d;
        }).collect(Collectors.toList());
    }

    private String overlayLiveStatus(ChatMessage m, Report report, Appeal appeal) {
        String type = m.getType() != null ? m.getType() : "text";
        if (report == null || m.getData() == null
                || (!"report".equals(type) && !"appeal".equals(type))) {
            return m.getData();
        }
        try {
            Map<String, Object> data = new LinkedHashMap<>(objectMapper.readValue(m.getData(), MAP_TYPE));
            data.put("status", report.getStatus() != null ? report.getStatus().name() : "PENDING");
            data.put("appealDeadline", report.getAppealDeadline() != null ? report.getAppealDeadline().toString() : null);
            data.put("appealedAt", report.getAppealedAt() != null ? report.getAppealedAt().toString() : null);
            data.put("refunded", report.getRefunded());
            data.put("appealStatus", appeal != null && appeal.getStatus() != null ? appeal.getStatus().name() : null);
            return objectMapper.writeValueAsString(data);
        } catch (Exception ignored) {
            return m.getData();
        }
    }

    private static final com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>> MAP_TYPE =
        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {};

    // Transactional so the push event is delivered after commit (and dropped on rollback).
    @PostMapping("/threads/{threadId}/messages")
    @org.springframework.transaction.annotation.Transactional
    public ChatMessageDTO send(@PathVariable Long threadId,
                               @jakarta.validation.Valid @RequestBody com.wegotcha.backend.dto.SendMessageRequest body) {
        Writer w = writer(threadId);
        ChatMessage m = post(w, ChatMessage.builder().threadId(threadId).body(body.getBody().trim()).build());
        return sentDto(m, w.user().getId());
    }

    // Not transactional: the upload is slow. ChatPhotoService saves the message in its own transaction.
    @PostMapping(value = "/threads/{threadId}/photos", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ChatMessageDTO sendPhoto(@PathVariable Long threadId,
                                    @RequestParam("file") org.springframework.web.multipart.MultipartFile file,
                                    @RequestParam("clientKey") String clientKey) {
        // Report threads sit just below zero; they take text only.
        if (threadId < 0 && threadId > -com.wegotcha.backend.service.ChatNotificationService.GIG_THREAD_BASE) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Photos can't be sent here");
        }
        Writer w = writer(threadId);
        ChatMessage m = photos.send(w.user().getId(), threadId, clientKey, file, data -> post(w,
            ChatMessage.builder().threadId(threadId).type("photo").body("Photo").data(data).build()));
        return sentDto(m, w.user().getId());
    }

    /** Someone allowed to write in a thread now. {@code me} is who they speak as; {@code recipient} can be null. */
    private record Writer(User user, Application application, User me, User recipient) {}

    private Writer writer(Long threadId) {
        User u = currentUser.requireNonAdmin();
        if (com.wegotcha.backend.service.ChatNotificationService.isGigThread(threadId)) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "System notifications can't be replied to");
        }
        Application application = requireParticipant(threadId, u);
        requireScreeningUnlockedForPoster(application, u);
        if (closedAt(endedAtOf(threadId, application)) != null) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, com.wegotcha.backend.service.ChatClosure.CLOSED_MESSAGE);
        }
        if (application != null && !accessService.canChat(application)) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Chat opens once the client screens your application");
        }
        if (isOrderThread(threadId) && !orderChat.find(threadId).map(
                com.wegotcha.backend.service.OrderChatService.OrderThread::open).orElse(false)) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "This order chat is closed");
        }
        // The thread stays readable, but a block stops new messages in both directions.
        User me = side(threadId, application, u);
        User recipient = otherParticipant(threadId, me, application);
        if (recipient != null && (blockService.isBlocked(me.getId(), recipient.getId())
                || (me != u && blockService.isBlocked(u.getId(), recipient.getId())))) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN,
                "You cannot send messages to this user. Unblock them first.");
        }

        return new Writer(u, application, me, recipient);
    }

    /** Saves the message and announces it. Call inside a transaction. */
    private ChatMessage post(Writer w, ChatMessage m) {
        User me = w.me(), u = w.user(), recipient = w.recipient();
        Long threadId = m.getThreadId();
        m.setSender(me);
        m.setSentById(me == u ? null : u.getId());
        msgRepo.save(m);
        if (recipient != null) {
            String name = ((me.getFirstName() != null ? me.getFirstName() : "") + " "
                + (me.getLastName() != null ? me.getLastName() : "")).trim();
            List<User> to = new ArrayList<>(List.of(recipient));
            to.addAll(staffBeside(threadId, w.application(), recipient));
            for (User r : to) {
                publisher.publishEvent(new com.wegotcha.backend.service.ChatMessageSentEvent(
                    threadId, m.getId(), u.getId(), name, r.getId(), m.getBody(), m.getType()));
            }
        }
        return m;
    }

    private static ChatMessageDTO sentDto(ChatMessage m, Long senderId) {
        ChatMessageDTO d = new ChatMessageDTO();
        d.setId(m.getId());
        d.setThreadId(m.getThreadId());
        d.setSenderId(senderId);
        d.setBody(m.getBody());
        d.setCreatedAt(m.getCreatedAt());
        d.setReadAt(m.getReadAt());
        d.setType(m.getType() != null ? m.getType() : "text");
        d.setData(m.getData());
        return d;
    }

    @PostMapping("/threads/{threadId}/read")
    public void markAsRead(@PathVariable Long threadId, @RequestBody(required = false) java.util.Map<String, Long> body) {
        User u = currentUser.requireNonAdmin();
        Application application = requireParticipant(threadId, u);
        requireScreeningUnlockedForPoster(application, u);
        User me = side(threadId, application, u);
        Long lastReadId = body != null ? body.get("lastReadId") : null;
        
        if (lastReadId != null) {
            List<ChatMessage> unreadMessages = msgRepo.findByThreadIdAndIdGreaterThan(threadId, 0L)
                .stream()
                .filter(m -> m.getId() <= lastReadId && m.getReadAt() == null
                    && (m.getSender() == null || !m.getSender().getId().equals(me.getId())))
                .toList();
            for (ChatMessage m : unreadMessages) {
                m.setReadAt(ManilaTime.now());
            }
            msgRepo.saveAll(unreadMessages);
        }
    }

    @PostMapping("/threads/{threadId}/report")
    public ReportDTO reportThread(
            @PathVariable Long threadId,
            @Valid @RequestBody CreateChatReportRequest request) {
        return reportService.createChatReport(currentUser.requireNonAdmin(), threadId, request);
    }

    /** Who the caller speaks as: themself, or the owner when they are staff there. Null when they have no part in the chat. */
    private User side(Long threadId, Application application, User u) {
        if (application != null) {
            if (application.getApplicant().getId().equals(u.getId()) || application.getJob().getPoster().getId().equals(u.getId())) return u;
            return staff.serviceOwner(u, application.getJob());
        }
        if (com.wegotcha.backend.service.ChatNotificationService.isStayThread(threadId)) {
            StayBooking b = stayRepo.findById(stayBookingId(threadId)).orElseThrow();
            if (b.getGuest().getId().equals(u.getId()) || b.getProperty().getOwner().getId().equals(u.getId())) return u;
            return staff.actFor(u, BusinessKind.PROPERTY, b.getProperty().getId(), b.getProperty().getOwner(), false);
        }
        if (isOrderThread(threadId)) {
            var ot = orderChat.find(threadId).orElseThrow();
            if (ot.isParticipant(u.getId())) return u;
            return ot.storeId() == null ? null : staff.actFor(u, BusinessKind.MERCHANT, ot.storeId(), ot.partner(), false);
        }
        return u;
    }

    /** Staff who should also hear a customer's message to the owner. */
    private List<User> staffBeside(Long threadId, Application application, User recipient) {
        if (application != null) {
            JobPost j = application.getJob();
            return j.getSourceType() == GigSourceType.SERVICE && j.getTargetProviderId() != null
                && recipient.getId().equals(application.getApplicant().getId())
                ? staff.activeStaff(BusinessKind.SERVICE, j.getTargetProviderId()) : List.of();
        }
        if (isOrderThread(threadId)) {
            var ot = orderChat.find(threadId).orElseThrow();
            return ot.storeId() != null && recipient.getId().equals(ot.partner().getId())
                ? staff.activeStaff(BusinessKind.MERCHANT, ot.storeId()) : List.of();
        }
        if (!com.wegotcha.backend.service.ChatNotificationService.isStayThread(threadId)) return List.of();
        Property p = stayRepo.findById(stayBookingId(threadId)).orElseThrow().getProperty();
        return recipient.getId().equals(p.getOwner().getId()) ? staff.activeStaff(BusinessKind.PROPERTY, p.getId()) : List.of();
    }

    private Application requireParticipant(Long threadId, User user) {
        if (threadId == 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "Conversation not found");
        }
        if (threadId > 0) {
            Application application = appRepo.findById(threadId).orElseThrow();
            if (side(threadId, application, user) == null) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Not a participant in this thread");
            }
            return application;
        }
        if (isOrderThread(threadId)) {
            if (side(threadId, null, user) == null) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Not a participant in this thread");
            }
            return null;
        }
        if (com.wegotcha.backend.service.ChatNotificationService.isStayThread(threadId)) {
            if (side(threadId, null, user) == null) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Not a participant in this thread");
            }
            return null;
        }
        if (com.wegotcha.backend.service.ChatNotificationService.isGigThread(threadId)) {
            long jobId = -threadId - com.wegotcha.backend.service.ChatNotificationService.GIG_THREAD_BASE;
            if (!jobRepo.findById(jobId).orElseThrow().getPoster().getId().equals(user.getId())) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Not a participant in this thread");
            }
            return null;
        }
        Report report = reportRepo.findById(-threadId).orElseThrow();
        boolean participant = report.getReporter().getId().equals(user.getId())
            || (report.getTargetUser() != null && report.getTargetUser().getId().equals(user.getId()));
        if (!participant) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Not a participant in this thread");
        }
        return null;
    }

    /** The other person in a thread the sender already passed requireParticipant for; null when nobody should be pushed. */
    private User otherParticipant(Long threadId, User sender, Application application) {
        User other;
        if (application != null) {
            User poster = application.getJob().getPoster();
            other = application.getApplicant().getId().equals(sender.getId()) ? poster : application.getApplicant();
            // A poster who has not unlocked screening can't open the chat, so don't point them at it.
            if (other == poster && isScreeningLockedForPoster(application.getJob(), poster)) return null;
        } else if (isOrderThread(threadId)) {
            other = orderChat.find(threadId).map(t -> t.other(sender.getId())).orElse(null);
        } else if (com.wegotcha.backend.service.ChatNotificationService.isStayThread(threadId)) {
            StayBooking b = stayRepo.findById(
                -threadId - com.wegotcha.backend.service.ChatNotificationService.STAY_THREAD_BASE).orElse(null);
            if (b == null) return null;
            other = b.getGuest().getId().equals(sender.getId()) ? b.getProperty().getOwner() : b.getGuest();
        } else {
            Report r = reportRepo.findById(-threadId).orElse(null);
            if (r == null) return null;
            other = r.getReporter().getId().equals(sender.getId()) ? r.getTargetUser() : r.getReporter();
        }
        return other == null || other.getId().equals(sender.getId()) ? null : other;
    }

    /** When this thread's work ended, or null if it is live or never closes (report threads). */
    private LocalDateTime endedAtOf(Long threadId, Application application) {
        if (application != null) return com.wegotcha.backend.service.ChatClosure.endedAt(application);
        if (isOrderThread(threadId)) return orderChat.find(threadId).map(
            com.wegotcha.backend.service.OrderChatService.OrderThread::endedAt).orElse(null);
        if (com.wegotcha.backend.service.ChatNotificationService.isStayThread(threadId)) {
            return stayRepo.findById(stayBookingId(threadId))
                .map(com.wegotcha.backend.service.ChatClosure::endedAt).orElse(null);
        }
        return null;
    }

    private static boolean isOrderThread(Long threadId) {
        return com.wegotcha.backend.service.ChatNotificationService.isDeliveryThread(threadId)
            || com.wegotcha.backend.service.ChatNotificationService.isStoreThread(threadId)
            || com.wegotcha.backend.service.ChatNotificationService.isPickupThread(threadId);
    }

    private boolean isScreeningLockedForPoster(JobPost job, User user) {
        return job.getPoster().getId().equals(user.getId())
            && job.getSourceType() != GigSourceType.SERVICE
            && !Boolean.TRUE.equals(job.getIsScreened());
    }

    private void requireScreeningUnlockedForPoster(Application application, User user) {
        if (application != null && isScreeningLockedForPoster(application.getJob(), user)) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Unlock screening before opening applicant chats");
        }
    }
}
