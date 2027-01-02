package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.Property;
import com.wegotcha.backend.domain.StayBooking;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ApplicationAccessService;
import com.wegotcha.backend.service.ChatNotificationService;
import com.wegotcha.backend.service.ReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChatControllerStayThreadTest {
    private final ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
    private final ApplicationRepository appRepo = mock(ApplicationRepository.class);
    private final JobPostRepository jobRepo = mock(JobPostRepository.class);
    private final ReportRepository reportRepo = mock(ReportRepository.class);
    private final AppealRepository appealRepo = mock(AppealRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ReportService reportService = mock(ReportService.class);
    private final StayBookingRepository stayRepo = mock(StayBookingRepository.class);
    private final ChatController controller = new ChatController(msgRepo, appRepo, jobRepo, reportRepo, appealRepo,
            currentUser, reportService, new ObjectMapper(), stayRepo, mock(ApplicationAccessService.class),
            mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class),
            mock(com.wegotcha.backend.service.OrderChatService.class), com.wegotcha.backend.support.TestStaff.none(),
            mock(com.wegotcha.backend.service.ChatPhotoService.class));

    private final User owner = User.builder().id(7L).build();
    private final User guest = User.builder().id(8L).build();
    private final User stranger = User.builder().id(9L).build();
    private final long threadId = ChatNotificationService.stayThreadId(12L);

    @BeforeEach
    void setUp() {
        Property property = Property.builder().id(3L).owner(owner).name("Villa").build();
        StayBooking booking = StayBooking.builder().id(12L).guest(guest).property(property).build();
        when(stayRepo.findById(12L)).thenReturn(Optional.of(booking));
        when(currentUser.requireNonAdmin()).thenReturn(guest);
    }

    @Test
    void guestAndOwnerCanOpenAStayThread() {
        controller.messages(threadId, null);

        when(currentUser.requireNonAdmin()).thenReturn(owner);
        controller.messages(threadId, null);

        verify(msgRepo, times(2)).findVisibleLatest(eq(threadId), any());
    }

    @Test
    void thirdUserIsRejected() {
        when(currentUser.requireNonAdmin()).thenReturn(stranger);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.messages(threadId, null));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(msgRepo, never()).findVisibleLatest(any(), any());
    }

    @Test
    void stayThreadUnreadCountIncludesSenderlessNotices() {
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        Property property = Property.builder().id(3L).owner(owner).name("Villa").build();
        StayBooking booking = StayBooking.builder().id(12L).guest(guest).property(property)
                .checkIn(java.time.LocalDate.now()).checkOut(java.time.LocalDate.now().plusDays(1)).build();
        when(stayRepo.findByPropertyOwnerIdOrderByCheckInDesc(eq(7L), any(org.springframework.data.domain.Pageable.class))).thenReturn(java.util.List.of(booking));
        when(msgRepo.countUnreadForUser(threadId, 7L)).thenReturn(2L);
        var t = controller.threads().stream().filter(x -> x.getId() == threadId).findFirst().orElseThrow();
        assertEquals(2, t.getUnreadCount());
    }
}
