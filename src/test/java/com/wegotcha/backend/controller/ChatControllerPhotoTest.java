package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.ChatMessageDTO;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Who may send a photo, and what the saved message and its push look like. */
class ChatControllerPhotoTest {
    private static final String DATA = "{\"url\":\"https://res.cloudinary.com/x/a.jpg\"}";

    private final ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
    private final ApplicationRepository appRepo = mock(ApplicationRepository.class);
    private final StayBookingRepository stayRepo = mock(StayBookingRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ApplicationAccessService access = mock(ApplicationAccessService.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final BlockService blocks = mock(BlockService.class);
    private final BusinessStaffService staff = mock(BusinessStaffService.class);
    private final ChatPhotoService photos = mock(ChatPhotoService.class);
    private final ChatController controller = new ChatController(msgRepo, appRepo, mock(JobPostRepository.class),
            mock(ReportRepository.class), mock(AppealRepository.class), currentUser, mock(ReportService.class),
            new ObjectMapper(), stayRepo, access, publisher, blocks, mock(OrderChatService.class), staff, photos);

    private final User poster = User.builder().id(7L).firstName("Pia").build();
    private final User applicant = User.builder().id(8L).firstName("Ali").build();
    private final MockMultipartFile file = new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[]{1});

    @BeforeEach
    @SuppressWarnings("unchecked")
    void theServiceStoresThePhoto() {
        when(photos.send(anyLong(), anyLong(), anyString(), any(), any()))
                .thenAnswer(i -> ((Function<String, ChatMessage>) i.getArgument(4)).apply(DATA));
    }

    private Application gig(boolean screened, LocalDateTime rejectedAt) {
        JobPost job = JobPost.builder().id(30L).poster(poster).isScreened(screened).build();
        Application app = Application.builder().id(40L).job(job).applicant(applicant).build();
        if (rejectedAt != null) {
            app.setStatus(ApplicationStatus.REJECTED);
            app.setStatusChangedAt(rejectedAt);
        }
        when(appRepo.findById(40L)).thenReturn(Optional.of(app));
        when(access.canChat(app)).thenReturn(true);
        return app;
    }

    private ChatMessageDTO sendAs(User u, long threadId) {
        when(currentUser.requireNonAdmin()).thenReturn(u);
        return controller.sendPhoto(threadId, file, "key-1");
    }

    private int refused(User u, long threadId) {
        int status = assertThrows(ResponseStatusException.class, () -> sendAs(u, threadId)).getStatusCode().value();
        verifyNoInteractions(photos);
        return status;
    }

    @Test
    void sendsAPhotoMessageAndPushesTheWordPhoto() {
        gig(true, null);
        ChatMessageDTO d = sendAs(applicant, 40L);

        assertEquals("photo", d.getType());
        assertEquals("Photo", d.getBody());
        assertEquals(DATA, d.getData());
        assertEquals(8L, d.getSenderId());
        ArgumentCaptor<ChatMessageSentEvent> e = ArgumentCaptor.forClass(ChatMessageSentEvent.class);
        verify(publisher).publishEvent(e.capture());
        assertEquals(7L, e.getValue().recipientId());
        assertEquals("Photo", e.getValue().body());
        assertEquals("photo", e.getValue().type());
    }

    @Test
    void strangerBlockedLockedClosedAndReportThreadsAreRefusedBeforeAnyUpload() {
        gig(true, null);
        assertEquals(403, refused(User.builder().id(99L).build(), 40L));

        when(blocks.isBlocked(8L, 7L)).thenReturn(true);
        assertEquals(403, refused(applicant, 40L));
        when(blocks.isBlocked(8L, 7L)).thenReturn(false);
        when(blocks.isBlocked(7L, 8L)).thenReturn(true);
        assertEquals(403, refused(poster, 40L));

        gig(false, null);
        assertEquals(403, refused(poster, 40L));

        gig(true, LocalDateTime.now().minusDays(2));
        assertEquals(409, refused(applicant, 40L));

        assertEquals(403, refused(applicant, -5L));
        assertEquals(403, refused(applicant, ChatNotificationService.gigThreadId(30L)));
    }

    @Test
    void staffPhotosAreCountedForThePersonTypingAndReachTheOtherSideAndStaff() {
        User worker = User.builder().id(50L).build();
        User other = User.builder().id(51L).build();
        Property property = Property.builder().id(3L).owner(poster).name("Villa").build();
        StayBooking stay = StayBooking.builder().id(12L).guest(applicant).property(property).build();
        when(stayRepo.findById(12L)).thenReturn(Optional.of(stay));
        when(staff.actFor(eq(worker), eq(BusinessKind.PROPERTY), eq(3L), eq(poster), anyBoolean())).thenReturn(poster);
        when(staff.activeStaff(BusinessKind.PROPERTY, 3L)).thenReturn(List.of(other));
        long threadId = ChatNotificationService.stayThreadId(12L);

        assertEquals(50L, sendAs(worker, threadId).getSenderId());
        verify(photos).send(eq(50L), eq(threadId), eq("key-1"), eq(file), any());

        sendAs(applicant, threadId);
        ArgumentCaptor<ChatMessageSentEvent> e = ArgumentCaptor.forClass(ChatMessageSentEvent.class);
        verify(publisher, times(3)).publishEvent(e.capture());
        assertEquals(List.of(8L, 7L, 51L), e.getAllValues().stream().map(ChatMessageSentEvent::recipientId).toList());
    }
}
