package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.ChatMessageDTO;
import com.wegotcha.backend.dto.ChatThreadDTO;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ApplicationAccessService;
import com.wegotcha.backend.service.ChatNotificationService;
import com.wegotcha.backend.service.ReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ChatControllerInboxTest {
    private final ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
    private final ApplicationRepository appRepo = mock(ApplicationRepository.class);
    private final JobPostRepository jobRepo = mock(JobPostRepository.class);
    private final ReportRepository reportRepo = mock(ReportRepository.class);
    private final AppealRepository appealRepo = mock(AppealRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final StayBookingRepository stayRepo = mock(StayBookingRepository.class);
    private final ChatController controller = new ChatController(msgRepo, appRepo, jobRepo, reportRepo, appealRepo,
            currentUser, mock(ReportService.class), new ObjectMapper(), stayRepo, mock(ApplicationAccessService.class),
            mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class),
            mock(com.wegotcha.backend.service.OrderChatService.class), com.wegotcha.backend.support.TestStaff.none(),
            mock(com.wegotcha.backend.service.ChatPhotoService.class));

    private final User poster = User.builder().id(7L).firstName("Pia").build();
    private final User applicant = User.builder().id(8L).firstName("Ali").build();
    private final JobPost job = JobPost.builder().id(30L).title("Fix roof").poster(poster).build();
    private final Application app = Application.builder().id(40L).job(job).applicant(applicant).build();

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(applicant);
    }

    private ChatMessage msg(long id, long threadId, String type, String body) {
        return ChatMessage.builder().id(id).threadId(threadId).type(type).body(body).build();
    }

    private ChatThreadDTO thread(long id) {
        return controller.threads().stream().filter(t -> t.getId() == id).findFirst().orElseThrow();
    }

    @Test
    void applicationThreadWithOnlySystemRowsIsListedButHasConversationFalse() {
        when(appRepo.findByApplicantIdOrJobPosterId(8L, 8L)).thenReturn(List.of(app));
        // findVisibleLatest excludes system rows, so it returns nothing; hasConversation is false.
        ChatThreadDTO t = thread(40L);
        assertFalse(t.getHasConversation());
        assertNull(t.getLastMessage());
        assertEquals(app.getCreatedAt(), t.getUpdatedAt());
    }

    @Test
    void applicationThreadWithATextMessageHasConversationTrueAndTextPreview() {
        when(appRepo.findByApplicantIdOrJobPosterId(8L, 8L)).thenReturn(List.of(app));
        // User-typed messages are stored with type NULL.
        when(msgRepo.findVisibleLatest(eq(40L), any(Pageable.class))).thenReturn(List.of(msg(1, 40L, null, "hello")));
        when(msgRepo.hasConversation(40L)).thenReturn(true);
        ChatThreadDTO t = thread(40L);
        assertTrue(t.getHasConversation());
        assertEquals("hello", t.getLastMessage());
        verify(msgRepo, never()).findTop1ByThreadIdOrderByCreatedAtDescIdDesc(any());
    }

    @Test
    void aChatSaysWhetherItIsAboutAServiceBookingOrAPostedGig() {
        when(appRepo.findByApplicantIdOrJobPosterId(8L, 8L)).thenReturn(List.of(app));
        assertFalse(thread(40L).getServiceBooking());
        job.setTargetGigsterId(8L);
        assertTrue(thread(40L).getServiceBooking());
        job.setTargetGigsterId(null);
        job.setTargetProviderId(3L);
        assertTrue(thread(40L).getServiceBooking());
    }

    @Test
    void stayThreadWithOnlySystemRowsHasConversationFalse() {
        Property property = Property.builder().id(3L).owner(poster).name("Villa").build();
        StayBooking booking = StayBooking.builder().id(12L).guest(applicant).property(property)
                .checkIn(LocalDate.now()).checkOut(LocalDate.now().plusDays(1)).build();
        when(stayRepo.findByGuestIdOrderByCheckInDesc(eq(8L), any(Pageable.class))).thenReturn(List.of(booking));
        ChatThreadDTO t = thread(ChatNotificationService.stayThreadId(12L));
        assertFalse(t.getHasConversation());
        assertNull(t.getLastMessage());
    }

    @Test
    void reportThreadAlwaysHasConversationTrue() {
        Report r = Report.builder().id(5L).application(app).reporter(applicant).targetUser(poster).build();
        when(reportRepo.findByReporterIdOrTargetUserId(8L, 8L)).thenReturn(List.of(r));
        assertTrue(thread(-5L).getHasConversation());
    }

    @Test
    void closedGigThreadsAreNoLongerListed() {
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(jobRepo.findByPosterIdAndStatus(7L, JobStatus.CANCELLED)).thenReturn(List.of(job));
        long gigThread = ChatNotificationService.gigThreadId(30L);
        when(msgRepo.findVisibleLatest(eq(gigThread), any(Pageable.class))).thenReturn(List.of(msg(1, gigThread, "system", "closed")));
        assertTrue(controller.threads().stream().noneMatch(t -> t.getId() == gigThread));
        verify(jobRepo, never()).findByPosterIdAndStatus(any(), any());
    }

    @Test
    void messagesLeaveOutLegacySystemRowsButKeepReportAndMarker() {
        when(appRepo.findById(40L)).thenReturn(Optional.of(app));
        // Repository returns newest first; the controller reverses to chronological order.
        when(msgRepo.findVisibleLatest(eq(40L), any(Pageable.class))).thenReturn(List.of(
                msg(4, 40L, "appeal", "a"), msg(3, 40L, "report", "r"), msg(2, 40L, "marker", "m"), msg(1, 40L, null, "hi")));
        List<ChatMessageDTO> out = controller.messages(40L, null);
        assertEquals(List.of("text", "marker", "report", "appeal"), out.stream().map(ChatMessageDTO::getType).toList());
        verify(msgRepo, never()).findByThreadIdOrderByCreatedAtDescIdDesc(any(), any());

        when(msgRepo.findVisibleAfter(eq(40L), eq(2L), any(Pageable.class))).thenReturn(List.of(msg(3, 40L, null, "new")));
        assertEquals("new", controller.messages(40L, 2L).get(0).getBody());
        verify(msgRepo, never()).findByThreadIdAndIdGreaterThanOrderByIdAsc(any(), any(), any());
    }

    @Test
    void visibilityQueriesKeepNullTypeUserMessagesAndDropSystem() throws Exception {
        // NULL <> 'system' is not true in SQL, so each filter must keep NULL rows explicitly.
        for (String name : List.of("findVisibleLatest", "findVisibleAfter", "countUnreadForUser")) {
            String jpql = java.util.Arrays.stream(ChatMessageRepository.class.getMethods())
                    .filter(m -> m.getName().equals(name)).findFirst().orElseThrow()
                    .getAnnotation(Query.class).value();
            assertTrue(jpql.contains("(m.type IS NULL OR m.type <> 'system')"), name);
        }
        String has = ChatMessageRepository.class.getMethod("hasConversation", Long.class).getAnnotation(Query.class).value();
        assertTrue(has.contains("m.type IS NULL OR m.type IN ('text', 'marker', 'photo')"));
    }
}
