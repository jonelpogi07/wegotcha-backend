package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateChatReportRequest;
import com.wegotcha.backend.dto.ReportDTO;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReportServiceTest {
    @Test
    void createsParticipantChatReportWithSanitizedSnapshot() {
        Fixture fixture = new Fixture();
        when(fixture.reportRepository.existsByTypeAndReporterIdAndChatThreadIdAndTargetUserIdAndStatusIn(
            eq(ReportType.CHAT_REPORT), eq(10L), eq(45L), eq(11L), anyCollection())).thenReturn(false);
        when(fixture.chatMessageRepository.findTop10ByThreadIdOrderByCreatedAtDescIdDesc(45L))
            .thenReturn(List.of(ChatMessage.builder()
                .id(2L)
                .threadId(45L)
                .sender(fixture.applicant)
                .body("Please see data:image/jpeg;base64,QUJDREVGRw==")
                .build()));
        when(fixture.reportRepository.save(any(Report.class))).thenAnswer(invocation -> {
            Report report = invocation.getArgument(0);
            report.setId(7L);
            return report;
        });

        ReportDTO result = fixture.service.createChatReport(
            fixture.reporter,
            45L,
            CreateChatReportRequest.builder()
                .reason("Data farming / Asking for personal info")
                .note("Asked me to share my number")
                .build());

        ArgumentCaptor<Report> saved = ArgumentCaptor.forClass(Report.class);
        verify(fixture.reportRepository).save(saved.capture());
        assertEquals(ReportType.CHAT_REPORT, saved.getValue().getType());
        assertEquals(45L, saved.getValue().getChatThreadId());
        assertEquals("Asked me to share my number", result.getNote());
        assertTrue(saved.getValue().getChatSnapshot().contains("[image attachment omitted]"));
        assertFalse(saved.getValue().getChatSnapshot().contains("QUJDREVGRw=="));
        assertNotNull(result.getReportedAt());
        assertEquals(7L, result.getId());
        verify(fixture.chatNotificationService, never()).postReportNotice(any(), anyString());
    }

    @Test
    void rejectsSelfReportsAndDuplicateActiveReports() {
        Fixture selfReport = new Fixture();
        selfReport.application = Application.builder()
            .id(45L)
            .job(JobPost.builder().id(8L).title("Test gig").poster(selfReport.reporter).build())
            .applicant(selfReport.reporter)
            .build();
        when(selfReport.applicationRepository.findByIdForUpdate(45L))
            .thenReturn(java.util.Optional.of(selfReport.application));

        ResponseStatusException selfException = assertThrows(ResponseStatusException.class, () ->
            selfReport.service.createChatReport(selfReport.reporter, 45L,
                CreateChatReportRequest.builder().reason("Other").build()));
        assertEquals(HttpStatus.BAD_REQUEST, selfException.getStatusCode());

        Fixture duplicate = new Fixture();
        when(duplicate.reportRepository.existsByTypeAndReporterIdAndChatThreadIdAndTargetUserIdAndStatusIn(
            eq(ReportType.CHAT_REPORT), eq(10L), eq(45L), eq(11L), anyCollection())).thenReturn(true);

        ResponseStatusException duplicateException = assertThrows(ResponseStatusException.class, () ->
            duplicate.service.createChatReport(duplicate.reporter, 45L,
                CreateChatReportRequest.builder().reason("Other").build()));
        assertEquals(HttpStatus.CONFLICT, duplicateException.getStatusCode());
        verify(duplicate.reportRepository, never()).save(any(Report.class));
    }

    private static final class Fixture {
        private final ReportRepository reportRepository = mock(ReportRepository.class);
        private final JobPostRepository jobRepository = mock(JobPostRepository.class);
        private final ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        private final ChatMessageRepository chatMessageRepository = mock(ChatMessageRepository.class);
        private final ChatNotificationService chatNotificationService = mock(ChatNotificationService.class);
        private final User reporter = User.builder().id(10L).firstName("Client").build();
        private final User applicant = User.builder().id(11L).firstName("Gigster").build();
        private Application application;
        private final ReportService service;

        private Fixture() {
            JobPost job = JobPost.builder().id(8L).title("Test gig")
                .poster(User.builder().id(10L).firstName("Client").build())
                .build();
            application = Application.builder().id(45L).job(job).applicant(applicant).build();
            when(applicationRepository.findByIdForUpdate(45L)).thenReturn(java.util.Optional.of(application));
            service = new ReportService(
                reportRepository,
                org.mockito.Mockito.mock(com.wegotcha.backend.repository.UserRepository.class),
                jobRepository, applicationRepository, chatMessageRepository, chatNotificationService,
                org.mockito.Mockito.mock(com.wegotcha.backend.repository.MerchantRepository.class),
                org.mockito.Mockito.mock(com.wegotcha.backend.repository.ServiceProviderRepository.class),
                org.mockito.Mockito.mock(com.wegotcha.backend.repository.PropertyRepository.class));
        }
    }
}
