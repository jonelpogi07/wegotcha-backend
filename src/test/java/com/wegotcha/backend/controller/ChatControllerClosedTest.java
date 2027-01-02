package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.ChatThreadDTO;
import com.wegotcha.backend.dto.SendMessageRequest;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ApplicationAccessService;
import com.wegotcha.backend.service.BlockService;
import com.wegotcha.backend.service.OrderChatService;
import com.wegotcha.backend.service.ReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ChatControllerClosedTest {
    private final ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
    private final ApplicationRepository appRepo = mock(ApplicationRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ApplicationAccessService access = mock(ApplicationAccessService.class);
    private final ChatController controller = new ChatController(msgRepo, appRepo, mock(JobPostRepository.class),
            mock(ReportRepository.class), mock(AppealRepository.class), currentUser, mock(ReportService.class),
            new ObjectMapper(), mock(StayBookingRepository.class), access,
            mock(org.springframework.context.ApplicationEventPublisher.class), mock(BlockService.class),
            mock(OrderChatService.class), com.wegotcha.backend.support.TestStaff.none(),
            mock(com.wegotcha.backend.service.ChatPhotoService.class));

    private final User poster = User.builder().id(7L).firstName("Pia").build();
    private final User applicant = User.builder().id(8L).firstName("Ali").build();

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(applicant);
    }

    private Application completedApp(long id, long jobId, LocalDateTime endedAt) {
        JobPost job = JobPost.builder().id(jobId).title("Job " + jobId).poster(poster)
                .status(JobStatus.COMPLETED).updatedAt(endedAt).isScreened(true).build();
        return Application.builder().id(id).job(job).applicant(applicant).status(ApplicationStatus.ACCEPTED).build();
    }

    @Test
    void listOmitsClosedThreadsAndSortsNewestActivityFirst() {
        Application closed = completedApp(1, 11, ManilaTime.now().minusHours(7));
        Application justEnded = completedApp(2, 12, ManilaTime.now().minusHours(5));
        Application live = completedApp(3, 13, ManilaTime.now());
        live.getJob().setStatus(JobStatus.IN_PROGRESS);
        justEnded.setCreatedAt(ManilaTime.now().minusDays(3));
        live.setCreatedAt(ManilaTime.now().minusDays(1));
        when(appRepo.findByApplicantIdOrJobPosterId(8L, 8L)).thenReturn(List.of(closed, justEnded, live));

        List<ChatThreadDTO> out = controller.threads();

        assertEquals(List.of(3L, 2L), out.stream().map(ChatThreadDTO::getId).toList());
        assertNull(out.get(0).getClosedAt());
    }

    @Test
    void singleThreadReturnsClosedThreadWithClosedAt() {
        LocalDateTime ended = ManilaTime.now().minusHours(8);
        Application closed = completedApp(1, 11, ended);
        when(appRepo.findById(1L)).thenReturn(Optional.of(closed));

        ChatThreadDTO t = controller.thread(1L);

        assertEquals(1L, t.getId());
        assertEquals(ended.plusHours(6), t.getClosedAt());
    }

    @Test
    void sendOnClosedThreadIs409ButOpenThreadSends() {
        Application closed = completedApp(1, 11, ManilaTime.now().minusHours(7));
        when(appRepo.findById(1L)).thenReturn(Optional.of(closed));
        SendMessageRequest req = new SendMessageRequest();
        req.setBody("hi");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.send(1L, req));
        assertEquals(409, ex.getStatusCode().value());
        assertEquals("This conversation closed 6 hours after it ended.", ex.getReason());
        verify(msgRepo, never()).save(any());

        Application open = completedApp(2, 12, ManilaTime.now().minusHours(5));
        when(appRepo.findById(2L)).thenReturn(Optional.of(open));
        when(access.canChat(open)).thenReturn(true);
        assertDoesNotThrow(() -> controller.send(2L, req));
        verify(msgRepo).save(any());
    }

    @Test
    void readingMessagesOfAClosedThreadStaysAllowed() {
        Application closed = completedApp(1, 11, ManilaTime.now().minusHours(9));
        when(appRepo.findById(1L)).thenReturn(Optional.of(closed));
        when(msgRepo.findVisibleLatest(eq(1L), any(Pageable.class))).thenReturn(List.of());
        assertDoesNotThrow(() -> controller.messages(1L, null));
    }
}
