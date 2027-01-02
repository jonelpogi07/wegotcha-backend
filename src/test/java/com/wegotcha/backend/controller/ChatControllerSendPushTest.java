package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.SendMessageRequest;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ApplicationAccessService;
import com.wegotcha.backend.service.ChatMessageSentEvent;
import com.wegotcha.backend.service.ChatNotificationService;
import com.wegotcha.backend.service.ReportService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The send path publishes one chat event addressed to the other participant, for every thread kind. */
class ChatControllerSendPushTest {
    private final ApplicationRepository appRepo = mock(ApplicationRepository.class);
    private final ReportRepository reportRepo = mock(ReportRepository.class);
    private final StayBookingRepository stayRepo = mock(StayBookingRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ApplicationAccessService access = mock(ApplicationAccessService.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final ChatController controller = new ChatController(mock(ChatMessageRepository.class), appRepo,
            mock(JobPostRepository.class), reportRepo, mock(AppealRepository.class), currentUser,
            mock(ReportService.class), new ObjectMapper(), stayRepo, access, publisher, org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class),
            mock(com.wegotcha.backend.service.OrderChatService.class), com.wegotcha.backend.support.TestStaff.none(),
            mock(com.wegotcha.backend.service.ChatPhotoService.class));

    private final User poster = User.builder().id(7L).firstName("Pia").lastName("Cruz").build();
    private final User applicant = User.builder().id(8L).firstName("Ali").build();

    private SendMessageRequest body(String text) {
        SendMessageRequest r = new SendMessageRequest();
        r.setBody(text);
        return r;
    }

    private ChatMessageSentEvent sentAs(User sender, long threadId) {
        when(currentUser.requireNonAdmin()).thenReturn(sender);
        controller.send(threadId, body("  hi there "));
        ArgumentCaptor<ChatMessageSentEvent> e = ArgumentCaptor.forClass(ChatMessageSentEvent.class);
        verify(publisher).publishEvent(e.capture());
        return e.getValue();
    }

    private Application gig(boolean screened) {
        JobPost job = JobPost.builder().id(30L).poster(poster).isScreened(screened).build();
        Application app = Application.builder().id(40L).job(job).applicant(applicant).build();
        when(appRepo.findById(40L)).thenReturn(Optional.of(app));
        when(access.canChat(app)).thenReturn(true);
        return app;
    }

    @Test
    void gigChatPushesThePoster() {
        gig(true);
        ChatMessageSentEvent e = sentAs(applicant, 40L);
        assertEquals(7L, e.recipientId());
        assertEquals(8L, e.senderId());
        assertEquals("Ali", e.senderName());
        assertEquals("hi there", e.body());
        assertEquals(40L, e.threadId());
        assertNull(e.type());
    }

    @Test
    void gigChatPushesTheApplicant() {
        gig(true);
        assertEquals(8L, sentAs(poster, 40L).recipientId());
    }

    @Test
    void posterStillLockedByScreeningIsNotPushed() {
        gig(false);
        when(currentUser.requireNonAdmin()).thenReturn(applicant);
        controller.send(40L, body("hi"));
        verify(publisher, never()).publishEvent(any());
    }

    @Test
    void stayChatPushesTheOtherSide() {
        Property property = Property.builder().id(3L).owner(poster).name("Villa").build();
        when(stayRepo.findById(12L)).thenReturn(Optional.of(
                StayBooking.builder().id(12L).guest(applicant).property(property).build()));
        long threadId = ChatNotificationService.stayThreadId(12L);
        ChatMessageSentEvent e = sentAs(applicant, threadId);
        assertEquals(7L, e.recipientId());
        assertEquals(threadId, e.threadId());
    }

    @Test
    void reportThreadPushesTheReporterWhenTargetReplies() {
        when(reportRepo.findById(5L)).thenReturn(Optional.of(
                Report.builder().id(5L).reporter(poster).targetUser(applicant).build()));
        assertEquals(7L, sentAs(applicant, -5L).recipientId());
    }

    @Test
    void reportThreadWithoutTargetPushesNobody() {
        when(reportRepo.findById(5L)).thenReturn(Optional.of(Report.builder().id(5L).reporter(poster).build()));
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        controller.send(-5L, body("hi"));
        verify(publisher, never()).publishEvent(any());
    }
}
