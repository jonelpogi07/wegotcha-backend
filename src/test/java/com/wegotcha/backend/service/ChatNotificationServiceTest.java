package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.ChatMessage;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.OfferEntry;
import com.wegotcha.backend.domain.Property;
import com.wegotcha.backend.domain.Report;
import com.wegotcha.backend.domain.ReportStatus;
import com.wegotcha.backend.domain.ReportType;
import com.wegotcha.backend.domain.StayBooking;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.ChatMessageRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class ChatNotificationServiceTest {
    private final ChatMessageRepository repository = mock(ChatMessageRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final ChatNotificationService service = new ChatNotificationService(repository, new ObjectMapper(), notifications, com.wegotcha.backend.support.TestStaff.none());

    private final User poster = User.builder().id(7L).firstName("Ana").lastName("Reyes").build();
    private final User gigster = User.builder().id(15L).firstName("Kai").lastName("Santos").build();
    private final JobPost job = JobPost.builder().id(8L).title("Garden cleanup").poster(poster).build();

    @Test
    void applicationNoticeNotifiesPosterAndWritesNoChatRow() {
        service.postApplicationNotice(Application.builder().id(45L).applicant(gigster).job(job).build());

        verify(notifications).notify(eq(poster), eq(gigster), eq(NotificationType.APPLICATION), anyString(),
            eq("Kai Santos applied to \"Garden cleanup\"."), eq("/my-gigs?gig=8"), eq("application:45"));
        verify(repository, never()).save(any());
    }

    @Test
    void invitationLinksToTheGig() {
        service.postInvitationNotice(45L, 8L, poster, gigster, "Garden cleanup");

        verify(notifications).notify(eq(gigster), eq(poster), eq(NotificationType.APPLICATION), anyString(),
            anyString(), eq("/jobs/8"), eq("invitation:45"));
    }

    @Test
    void directServiceRequestLinksToRequests() {
        service.postDirectServiceRequestNotice(Application.builder().id(45L).applicant(gigster).job(job).build());
        verify(notifications).notify(eq(gigster), eq(poster), eq(NotificationType.SERVICE), anyString(),
            anyString(), eq("/my-gigs?tab=direct"), eq("direct-service-request:45"));

        JobPost booking = JobPost.builder().id(9L).title("Haircut").poster(poster).targetGigsterId(15L).build();
        service.postDirectServiceRequestNotice(Application.builder().id(46L).applicant(gigster).job(booking).build());
        verify(notifications).notify(eq(gigster), eq(poster), eq(NotificationType.SERVICE), anyString(),
            anyString(), eq("/explore?tab=gigsters&pill=incoming"), eq("direct-service-request:46"));
    }

    @Test
    void chatReportOutcomeNotifiesOnlyTheReporter() {
        Report report = Report.builder().id(9L).job(job).reporter(poster).targetUser(gigster)
            .application(Application.builder().id(45L).build()).type(ReportType.CHAT_REPORT).chatThreadId(45L)
            .status(ReportStatus.RESOLVED).build();

        service.postReportOutcome(report);

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(notifications).notify(eq(poster), isNull(), eq(NotificationType.REPORT), anyString(),
            body.capture(), eq("/messages/45"), eq("report-outcome:9:RESOLVED"));
        assertFalse(body.getValue().contains("GigCoin"));
        verify(notifications, never()).notify(eq(gigster), any(), any(), any(), any(), any(), any());
    }

    @Test
    void gigReportOutcomeStillNotifiesBothSides() {
        Report report = Report.builder().id(9L).job(job).reporter(poster).targetUser(gigster)
            .application(Application.builder().id(45L).build()).status(ReportStatus.REJECTED).build();

        service.postReportOutcome(report);

        verify(notifications).notify(eq(poster), isNull(), eq(NotificationType.REPORT), anyString(),
            anyString(), eq("/messages/-9"), eq("report-outcome:9:REJECTED"));
        verify(notifications).notify(eq(gigster), isNull(), eq(NotificationType.REPORT), anyString(),
            anyString(), eq("/messages/-9"), eq("report-outcome:9:REJECTED"));
    }

    @Test
    void counterOfferWritesMarkerAndNotifiesOtherSide() {
        Application application = Application.builder().id(45L).applicant(gigster).job(job).build();
        application.propose(OfferEntry.Party.POSTER, 450.0, null);

        service.postCounterOfferNotice(application);

        ArgumentCaptor<ChatMessage> saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(repository).save(saved.capture());
        assertEquals("marker", saved.getValue().getType());
        assertEquals("Counteroffer: ₱450", saved.getValue().getBody());
        assertEquals(45L, saved.getValue().getThreadId());
        verify(notifications).notify(eq(gigster), eq(poster), eq(NotificationType.OFFER), anyString(),
            anyString(), eq("/my-gigs?tab=applied"), eq("counter-offer:45:0"));
    }

    @Test
    void markerIsIdempotentOnEventKey() {
        when(repository.existsByThreadIdAndTypeAndDataContaining(eq(45L), eq("marker"), anyString()))
            .thenReturn(false, true);
        Application application = Application.builder().id(45L).applicant(gigster).job(job).build();

        service.postOfferAcceptedNotice(application);
        service.postOfferAcceptedNotice(application);

        ArgumentCaptor<ChatMessage> saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(repository).save(saved.capture());
        assertEquals("Accepted", saved.getValue().getBody());
        verify(notifications, times(2)).notify(eq(poster), eq(gigster), eq(NotificationType.OFFER), anyString(),
            eq("Kai Santos accepted your offer for \"Garden cleanup\". When they arrive, open the gig and show your arrival code."), eq("/messages/45"), eq("offer-accepted:45"));
    }

    @Test
    void invitationAcceptThenHireOfferAcceptAreDistinctEvents() {
        Application application = Application.builder().id(45L).applicant(gigster).job(job).build();

        service.postInvitationAcceptedNotice(application);
        service.postOfferAcceptedNotice(application);

        verify(notifications).notify(eq(poster), eq(gigster), eq(NotificationType.OFFER), eq("Invitation accepted"),
            anyString(), eq("/messages/45"), eq("invitation-accepted:45"));
        verify(notifications).notify(eq(poster), eq(gigster), eq(NotificationType.OFFER), eq("Offer accepted"),
            anyString(), eq("/messages/45"), eq("offer-accepted:45"));
        verify(repository).existsByThreadIdAndTypeAndDataContaining(45L, "marker", "\"eventKey\":\"invitation-accepted:45\"");
        verify(repository).existsByThreadIdAndTypeAndDataContaining(45L, "marker", "\"eventKey\":\"offer-accepted:45\"");
        verify(repository, times(2)).save(any());
    }

    @Test
    void reportNoticeKeepsReportCardAndNotifiesTarget() {
        Report report = Report.builder().id(9L).job(job).reporter(poster).targetUser(gigster)
            .application(Application.builder().id(45L).build()).reason("No-show").build();

        service.postReportNotice(report, "CLIENT");

        ArgumentCaptor<ChatMessage> saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(repository).save(saved.capture());
        assertEquals("report", saved.getValue().getType());
        assertEquals(-9L, saved.getValue().getThreadId());
        verify(notifications).notify(eq(gigster), eq(poster), eq(NotificationType.REPORT), anyString(),
            anyString(), eq("/messages/-9"), eq("report:9"));
    }

    @Test
    void stayNoticeWithNullRecipientNotifiesGuestAndOwnerAndWritesNoChatRow() {
        User owner = User.builder().id(3L).build();
        User guest = User.builder().id(4L).build();
        Property property = Property.builder().id(3L).name("Villa").owner(owner).build();
        StayBooking booking = StayBooking.builder().id(12L).property(property).guest(guest).build();

        service.postStayNotice(booking, "Stay completed automatically 3 days after check-out.", null);

        String link = "/messages/" + ChatNotificationService.stayThreadId(12L);
        verify(notifications).notify(eq(guest), isNull(), eq(NotificationType.STAY), anyString(),
            eq("Stay completed automatically 3 days after check-out."), eq(link), anyString());
        verify(notifications).notify(eq(owner), eq(guest), eq(NotificationType.STAY), anyString(),
            eq("Stay completed automatically 3 days after check-out."), eq(link), anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void alertsThatAskForAnAnswerOpenThePageWithTheButtons() {
        Application application = Application.builder().id(45L).applicant(gigster).job(job).build();
        service.postOfferNotice(application);
        verify(notifications).notify(eq(gigster), eq(poster), eq(NotificationType.OFFER), eq("New offer"),
            anyString(), eq("/jobs/8"), eq("offer:45"));

        User owner = User.builder().id(3L).build();
        User guest = User.builder().id(4L).build();
        StayBooking booking = StayBooking.builder().id(12L).status(com.wegotcha.backend.domain.StayStatus.PENDING).guest(guest)
            .property(Property.builder().id(3L).owner(owner).build()).build();
        service.postStayNotice(booking, "wants a room", owner);
        verify(notifications).notify(eq(owner), eq(guest), eq(NotificationType.STAY), eq("New booking request"),
            anyString(), eq("/explore?tab=properties&pill=incoming"), anyString());
        service.postStayNotice(booking, "counter", guest);
        verify(notifications).notify(eq(guest), isNull(), eq(NotificationType.STAY), eq("Stay price update"),
            anyString(), eq("/explore?tab=properties&pill=mine"), anyString());
        booking.setStatus(com.wegotcha.backend.domain.StayStatus.AWAITING_PAYMENT);
        booking.setDownpaymentRound(1);
        service.postStayNotice(booking, "pay", guest);
        verify(notifications).notify(eq(guest), isNull(), eq(NotificationType.STAY), eq("Stay downpayment"),
            eq("pay"), eq("/explore?tab=properties&pill=mine"), eq("stay:12:AWAITING_PAYMENT:d1"));
        booking.setDownpaymentRound(3);
        service.postStayNotice(booking, "not received", guest);
        verify(notifications).notify(eq(guest), isNull(), eq(NotificationType.STAY), eq("Stay downpayment"),
            eq("not received"), anyString(), eq("stay:12:AWAITING_PAYMENT:d3"));
        booking.setStatus(com.wegotcha.backend.domain.StayStatus.CONFIRMED);
        service.postStayNotice(booking, "confirmed", guest);
        verify(notifications).notify(eq(guest), isNull(), eq(NotificationType.STAY), eq("Stay confirmed"),
            anyString(), eq("/messages/" + ChatNotificationService.stayThreadId(12L)), anyString());
    }

    @Test
    void bookingAnswersReachTheClient() {
        Application application = Application.builder().id(45L).applicant(gigster).job(job).build();
        service.postBookingAcceptedNotice(application);
        service.postBookingDeclinedNotice(application, 25);
        verify(notifications).notify(eq(poster), eq(gigster), eq(NotificationType.OFFER), eq("Booking accepted"),
            eq("Kai Santos accepted your booking for \"Garden cleanup\". When they arrive, open the gig and show your arrival code."), eq("/messages/45"), eq("booking-accepted:45"));
        verify(notifications).notify(eq(poster), eq(gigster), eq(NotificationType.OFFER), eq("Booking declined"),
            eq("Kai Santos declined your booking for \"Garden cleanup\". Your 25 GigCoins are back in your balance."), eq("/explore?tab=services&pill=mine"), eq("booking-declined:45"));
    }

    @Test
    void completedGigTellsTheOtherSide() {
        Application application = Application.builder().id(45L).applicant(gigster).job(job).build();
        service.postGigCompletedNotice(application, poster);
        verify(notifications).notify(eq(gigster), eq(poster), eq(NotificationType.GIG), eq("Gig completed"),
            contains("Garden cleanup"), eq("/jobs/8"), eq("gig-completed:45"));
        service.postGigCompletedNotice(application, gigster);
        verify(notifications).notify(eq(poster), eq(gigster), eq(NotificationType.GIG), eq("Gig completed"),
            contains("Garden cleanup"), eq("/jobs/8"), eq("gig-completed:45"));
    }

    @Test
    void gigExpiredToPosterWritesNoChatRow() {
        service.postGigExpiredNoticeToPoster(job);

        verify(notifications).notify(eq(poster), isNull(), eq(NotificationType.GIG), anyString(),
            eq("\"Garden cleanup\" was closed because its scheduled time has passed."), eq("/jobs/8"), eq("gig-expired-poster:8"));
        verify(repository, never()).save(any());
    }

    @Test
    void gigCancelledTellsOnlyApplicantsStillInPlay() {
        for (ApplicationStatus status : ApplicationStatus.values()) {
            service.postGigCancelledNotice(Application.builder().id(100L + status.ordinal()).applicant(gigster).job(job).status(status).build(), "");
        }

        for (ApplicationStatus status : ApplicationStatus.values()) {
            boolean told = status != ApplicationStatus.REJECTED && status != ApplicationStatus.CANCELLED;
            verify(notifications, times(told ? 1 : 0)).notify(eq(gigster), isNull(), eq(NotificationType.GIG), eq("Gig cancelled"),
                eq("\"Garden cleanup\" was cancelled."), eq("/jobs/8"), eq("gig-cancelled:" + (100 + status.ordinal())));
        }
    }

    @Test
    void threadRangesDoNotOverlap() {
        long gig = ChatNotificationService.gigThreadId(5L);
        long stay = ChatNotificationService.stayThreadId(5L);
        assertTrue(ChatNotificationService.isGigThread(gig));
        assertFalse(ChatNotificationService.isGigThread(stay));
        assertTrue(ChatNotificationService.isStayThread(stay));
        assertFalse(ChatNotificationService.isStayThread(gig));
        assertFalse(ChatNotificationService.isGigThread(-7L));
        assertFalse(ChatNotificationService.isStayThread(-7L));
        assertFalse(ChatNotificationService.isGigThread(null));
    }
}
