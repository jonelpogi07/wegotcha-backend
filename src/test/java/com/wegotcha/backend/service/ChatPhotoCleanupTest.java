package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** When a chat photo goes. Whether a report holds it is a query, tested on a real database in ReportHoldTest. */
class ChatPhotoCleanupTest {
    private final ChatPhotoRepository photos = mock(ChatPhotoRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ReportRepository reports = mock(ReportRepository.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final StayBookingRepository stays = mock(StayBookingRepository.class);
    private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);
    private final CloudinaryService cloudinary = mock(CloudinaryService.class);
    private final ChatPhotoCleanup cleanup = new ChatPhotoCleanup(photos, messages, reports, applications, stays, orders,
            cloudinary, mock(PlatformTransactionManager.class));

    private final ChatMessage message = ChatMessage.builder().id(9L).type("photo").data("{\"url\":\"x\"}").build();

    private static LocalDateTime daysAgo(int days) { return ManilaTime.now().minusDays(days); }

    private ChatPhoto photo(long threadId, int daysOld) {
        ChatPhoto p = ChatPhoto.builder().id(1L).threadId(threadId).messageId(9L).publicId("p1").createdAt(daysAgo(daysOld)).build();
        when(photos.findThreadIdsWithPhotos()).thenReturn(List.of(threadId));
        when(photos.findByThreadIdAndDeletedAtIsNullAndMessageIdIsNotNull(threadId)).thenReturn(List.of(p));
        when(messages.findById(9L)).thenReturn(Optional.of(message));
        return p;
    }

    private boolean goes(ChatPhoto p) {
        p.setDeletedAt(null);
        cleanup.sweep();
        return p.getDeletedAt() != null;
    }

    private void gig(JobStatus job, ApplicationStatus application, int endedDaysAgo) {
        JobPost j = JobPost.builder().id(30L).status(job).updatedAt(daysAgo(endedDaysAgo)).build();
        when(applications.findById(40L)).thenReturn(Optional.of(Application.builder().id(40L).job(j).status(application)
                .statusChangedAt(daysAgo(endedDaysAgo)).build()));
    }

    @Test
    void aWeekAfterTheGigEnds() {
        ChatPhoto p = photo(40L, 100);
        gig(JobStatus.COMPLETED, ApplicationStatus.ACCEPTED, 6);
        assertFalse(goes(p));
        gig(JobStatus.COMPLETED, ApplicationStatus.ACCEPTED, 7);
        assertTrue(goes(p));
        gig(JobStatus.CANCELLED, ApplicationStatus.ACCEPTED, 7);
        assertTrue(goes(p));
        gig(JobStatus.OPEN, ApplicationStatus.REJECTED, 7);
        assertTrue(goes(p));
        assertEquals("{\"expired\":true}", message.getData());
        verify(cloudinary, times(3)).deletePhoto("p1");
        verify(photos, times(3)).save(p);
    }

    @Test
    void aStayWithARefundWaitsAWeekMore() {
        ChatPhoto p = photo(ChatNotificationService.stayThreadId(12L), 10);
        StayBooking b = StayBooking.builder().id(12L).status(StayStatus.CANCELLED).cancelledAt(daysAgo(13))
                .downpaymentRefund(100.0).guest(User.builder().id(8L).build()).property(Property.builder().id(3L).build()).build();
        when(stays.findById(12L)).thenReturn(Optional.of(b));
        assertFalse(goes(p));
        b.setCancelledAt(daysAgo(14));
        assertTrue(goes(p));
    }

    @Test
    void aWeekAfterAnOrderIsDeliveredEvenInTheRidersThreads() {
        ChatPhoto p = photo(ChatNotificationService.pickupThreadId(54L), 10);
        when(orders.findById(54L)).thenReturn(Optional.of(MerchantOrder.builder().id(54L)
                .status(MerchantOrderStatus.DELIVERED).deliveredAt(daysAgo(7)).build()));
        assertTrue(goes(p));
    }

    @Test
    void aChatThatNeverEndsKeepsAPhotoNinetyDays() {
        gig(JobStatus.IN_PROGRESS, ApplicationStatus.ACCEPTED, 200);
        assertFalse(goes(photo(40L, 89)));
        assertTrue(goes(photo(40L, 90)));
    }

    @Test
    void anOpenReportKeepsThePhotos() {
        gig(JobStatus.COMPLETED, ApplicationStatus.ACCEPTED, 30);
        ChatPhoto p = photo(40L, 30);
        when(reports.holdsChatPhotos(eq(List.of(40L)), eq(30L), isNull(), isNull(), isNull(), any())).thenReturn(true);
        assertFalse(goes(p));
        verifyNoInteractions(cloudinary);
    }

    @Test
    void aFailedDeleteKeepsTheRecordAndTheOthersStillGo() {
        gig(JobStatus.COMPLETED, ApplicationStatus.ACCEPTED, 30);
        ChatPhoto stuck = photo(40L, 30);
        ChatPhoto fine = ChatPhoto.builder().id(2L).threadId(40L).messageId(10L).publicId("p2").createdAt(daysAgo(30)).build();
        when(photos.findByThreadIdAndDeletedAtIsNullAndMessageIdIsNotNull(40L)).thenReturn(List.of(stuck, fine));
        doThrow(new IllegalStateException("down")).when(cloudinary).deletePhoto("p1");

        cleanup.sweep();

        assertNull(stuck.getDeletedAt());
        assertEquals("{\"url\":\"x\"}", message.getData());
        assertNotNull(fine.getDeletedAt());
    }

    @Test
    void abandonedUploadsAreDeletedAndRemoved() {
        ChatPhoto p = ChatPhoto.builder().id(3L).publicId("p3").createdAt(daysAgo(1)).build();
        when(photos.findByMessageIdIsNullAndCreatedAtBefore(argThat(t -> t.isBefore(ManilaTime.now().minusMinutes(59))
                && t.isAfter(ManilaTime.now().minusMinutes(61))))).thenReturn(List.of(p));
        cleanup.sweep();
        verify(cloudinary).deletePhoto("p3");
        verify(photos).deleteUnsent(3L, p.getCreatedAt());
    }
}
