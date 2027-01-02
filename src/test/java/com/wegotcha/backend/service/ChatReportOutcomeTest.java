package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.ChatMessageRepository;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

/** Only the reporter hears how a stay or order chat report ended. */
class ChatReportOutcomeTest {
    private final NotificationService notifications = mock(NotificationService.class);
    private final ChatNotificationService service = new ChatNotificationService(mock(ChatMessageRepository.class),
            new ObjectMapper(), notifications, com.wegotcha.backend.support.TestStaff.none());
    private final User reporter = User.builder().id(1L).build();

    private Report report(String kind, long id, long thread, ReportStatus status) {
        return Report.builder().id(9L).type(ReportType.CHAT_REPORT).reporter(reporter).targetUser(User.builder().id(2L).build())
                .targetKind(kind).targetId(id).chatThreadId(thread).status(status).build();
    }

    @Test
    void tellsTheReporterAboutAStayOrAnOrder() {
        long stay = ChatNotificationService.stayThreadId(12L);
        service.postReportOutcome(report("STAY_BOOKING", 12L, stay, ReportStatus.RESOLVED));
        verify(notifications).notify(reporter, null, NotificationType.REPORT, "Chat report reviewed",
                "We reviewed your chat report about 'Stay #12' and took action. Thanks for letting us know.",
                "/messages/" + stay, "report-outcome:9:RESOLVED");

        long order = ChatNotificationService.storeThreadId(54L);
        service.postReportOutcome(report("MERCHANT_ORDER", 54L, order, ReportStatus.REJECTED));
        verify(notifications).notify(reporter, null, NotificationType.REPORT, "Chat report reviewed",
                "We reviewed your chat report about 'Order #54' and found no violation.",
                "/messages/" + order, "report-outcome:9:REJECTED");
        verifyNoMoreInteractions(notifications);
    }
}
