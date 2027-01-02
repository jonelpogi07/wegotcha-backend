package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/** Deletes chat photos a week after the transaction ends, unless a report is open. */
@Slf4j
@Service
public class ChatPhotoCleanup {
    private static final int DAYS_AFTER_END = 7;
    /** For a chat that never ends, counted from the day the photo was sent. */
    private static final int MAX_DAYS = 90;

    private final ChatPhotoRepository photos;
    private final ChatMessageRepository messages;
    private final ReportRepository reports;
    private final ApplicationRepository applications;
    private final StayBookingRepository stays;
    private final MerchantOrderRepository orders;
    private final CloudinaryService cloudinary;
    private final TransactionTemplate tx;

    public ChatPhotoCleanup(ChatPhotoRepository photos, ChatMessageRepository messages, ReportRepository reports,
                            ApplicationRepository applications, StayBookingRepository stays, MerchantOrderRepository orders,
                            CloudinaryService cloudinary, PlatformTransactionManager transactions) {
        this.photos = photos;
        this.messages = messages;
        this.reports = reports;
        this.applications = applications;
        this.stays = stays;
        this.orders = orders;
        this.cloudinary = cloudinary;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Also runs at start, because the free server sleeps. A photo that cannot be deleted is tried again next time. */
    @Scheduled(fixedRate = 86_400_000)
    public void sweep() {
        for (ChatPhoto p : photos.findByMessageIdIsNullAndCreatedAtBefore(ManilaTime.now().minusHours(1))) {
            try {
                cloudinary.deletePhoto(p.getPublicId());
                photos.deleteUnsent(p.getId(), p.getCreatedAt());
            } catch (RuntimeException e) {
                log.warn("Could not delete unsent chat photo {}, will try again", p.getId(), e);
            }
        }
        for (Long threadId : photos.findThreadIdsWithPhotos()) {
            try {
                // The transaction lets the lazy fields load; the slow deletes happen outside it.
                for (ChatPhoto p : tx.execute(s -> due(threadId))) delete(p);
            } catch (RuntimeException e) {
                log.warn("Could not clean the photos of thread {}, will try again", threadId, e);
            }
        }
    }

    private List<ChatPhoto> due(long threadId) {
        LocalDateTime now = ManilaTime.now();
        LocalDateTime endedAt = null;
        List<Long> threads = List.of(threadId);
        Long jobId = null, orderId = ChatNotificationService.orderIdOf(threadId), propertyId = null, guestId = null;
        if (threadId > 0) {
            Application a = applications.findById(threadId).orElse(null);
            if (a != null) {
                endedAt = ChatClosure.endedAt(a);
                if (a.getJob() != null) jobId = a.getJob().getId();
            }
        } else if (orderId != null) {
            // One report about an order holds all three of its chats.
            threads = List.of(ChatNotificationService.deliveryThreadId(orderId), ChatNotificationService.storeThreadId(orderId),
                    ChatNotificationService.pickupThreadId(orderId));
            endedAt = orders.findById(orderId).map(ChatClosure::endedAt).orElse(null);
        } else if (ChatNotificationService.isStayThread(threadId)) {
            StayBooking b = stays.findById(-threadId - ChatNotificationService.STAY_THREAD_BASE).orElse(null);
            if (b != null) {
                endedAt = ChatClosure.endedAt(b);
                propertyId = b.getProperty().getId();
                guestId = b.getGuest().getId();
            }
        }
        LocalDateTime ended = endedAt;
        List<ChatPhoto> due = photos.findByThreadIdAndDeletedAtIsNullAndMessageIdIsNotNull(threadId).stream()
                .filter(p -> ended != null ? !ended.isAfter(now.minusDays(DAYS_AFTER_END))
                        : !p.getCreatedAt().isAfter(now.minusDays(MAX_DAYS)))
                .toList();
        if (due.isEmpty() || reports.holdsChatPhotos(threads, jobId, orderId, propertyId, guestId, now)) return List.of();
        return due;
    }

    private void delete(ChatPhoto p) {
        try {
            cloudinary.deletePhoto(p.getPublicId());
            messages.findById(p.getMessageId()).ifPresent(m -> {
                m.setData("{\"expired\":true}");
                messages.save(m);
            });
            p.setDeletedAt(ManilaTime.now());
            photos.save(p);
        } catch (RuntimeException e) {
            log.warn("Could not delete chat photo {}, will try again", p.getId(), e);
        }
    }
}
