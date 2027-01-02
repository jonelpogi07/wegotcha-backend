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

    @Test
    void eachSideOfAStayChatCanReportTheOther() {
        Fixture f = new Fixture();
        User owner = User.builder().id(20L).build();
        Property inn = Property.builder().id(3L).owner(owner).build();
        when(f.stays.findByIdForUpdate(12L)).thenReturn(java.util.Optional.of(
            StayBooking.builder().id(12L).guest(f.applicant).property(inn).build()));
        long thread = ChatNotificationService.stayThreadId(12L);

        assertReport(f, f.applicant, thread, owner, "STAY_BOOKING", 12L);
        assertReport(f, owner, thread, f.applicant, "STAY_BOOKING", 12L);
        assertEquals(403, f.refused(f.reporter, thread)); // staff and strangers are not a side
    }

    @Test
    void eachSideOfTheThreeOrderChatsCanReportTheOther() {
        Fixture f = new Fixture();
        User client = User.builder().id(30L).build();
        User riderUser = User.builder().id(31L).build();
        User owner = User.builder().id(32L).build();
        MerchantOrder order = MerchantOrder.builder().id(54L).client(client)
            .merchant(Merchant.builder().owner(owner).build()).rider(PartnerRider.builder().user(riderUser).build()).build();
        when(f.orders.findByIdForUpdate(54L)).thenReturn(java.util.Optional.of(order));
        long delivery = ChatNotificationService.deliveryThreadId(54L);
        long store = ChatNotificationService.storeThreadId(54L);
        long pickup = ChatNotificationService.pickupThreadId(54L);

        assertReport(f, client, delivery, riderUser, "MERCHANT_ORDER", 54L);
        assertReport(f, riderUser, delivery, client, "MERCHANT_ORDER", 54L);
        assertReport(f, client, store, owner, "MERCHANT_ORDER", 54L);
        assertReport(f, owner, store, client, "MERCHANT_ORDER", 54L);
        assertReport(f, riderUser, pickup, owner, "MERCHANT_ORDER", 54L);
        assertReport(f, owner, pickup, riderUser, "MERCHANT_ORDER", 54L);
        assertEquals(403, f.refused(owner, delivery));
        assertEquals(403, f.refused(client, pickup));

        order.setRider(null);
        assertEquals(400, f.refused(client, delivery));
        assertEquals(400, f.refused(owner, pickup));
        assertEquals(403, f.refused(f.reporter, delivery));

        order.setClient(owner); // an owner ordering from their own store
        assertEquals(400, f.refused(owner, store));
    }

    @Test
    void systemAndReportThreadsCannotBeReportedAndOneOpenReportPerChat() {
        Fixture f = new Fixture();
        assertEquals(400, f.refused(f.reporter, -5L));
        assertEquals(400, f.refused(f.reporter, ChatNotificationService.gigThreadId(8L)));
        assertEquals(400, f.refused(f.reporter, 0L));

        when(f.stays.findByIdForUpdate(12L)).thenReturn(java.util.Optional.of(StayBooking.builder().id(12L).guest(f.reporter)
            .property(Property.builder().owner(f.applicant).build()).build()));
        when(f.reportRepository.existsByTypeAndReporterIdAndChatThreadIdAndTargetUserIdAndStatusIn(
            eq(ReportType.CHAT_REPORT), eq(10L), anyLong(), eq(11L), anyCollection())).thenReturn(true);
        assertEquals(409, f.refused(f.reporter, ChatNotificationService.stayThreadId(12L)));
    }

    @Test
    void keepsThePhotosAmongTheTenNewestMessagesAndHidesTheBookingFromTheReportedPerson() {
        Fixture f = new Fixture();
        when(f.chatMessageRepository.findTop10ByThreadIdOrderByCreatedAtDescIdDesc(45L)).thenReturn(List.of(
            ChatMessage.builder().type("photo").body("Photo").data("{\"url\":\"https://res.cloudinary.com/x/b.jpg\"}").build(),
            ChatMessage.builder().type("photo").body("Photo").data("{\"expired\":true}").build(),
            ChatMessage.builder().body("hi").build(),
            ChatMessage.builder().type("photo").body("Photo").data("{\"url\":\"https://res.cloudinary.com/x/a.jpg\"}").build()));
        when(f.reportRepository.save(any(Report.class))).thenAnswer(i -> i.getArgument(0));

        f.service.createChatReport(f.reporter, 45L, CreateChatReportRequest.builder().reason("Other").build());

        ArgumentCaptor<Report> saved = ArgumentCaptor.forClass(Report.class);
        verify(f.reportRepository).save(saved.capture());
        assertEquals(List.of("https://res.cloudinary.com/x/a.jpg", "https://res.cloudinary.com/x/b.jpg"), saved.getValue().getChatPhotos());

        saved.getValue().setTargetKind("STAY_BOOKING");
        saved.getValue().setTargetId(12L);
        ReportDTO theirs = f.service.toDto(saved.getValue(), 11L);
        assertNull(theirs.getReporterId());
        assertNull(theirs.getTargetKind());
        assertNull(theirs.getTargetId());
        assertEquals(12L, f.service.toDto(saved.getValue(), 10L).getTargetId());
    }

    private static void assertReport(Fixture f, User by, long thread, User about, String kind, Long id) {
        clearInvocations(f.reportRepository);
        when(f.reportRepository.save(any(Report.class))).thenAnswer(i -> i.getArgument(0));
        f.service.createChatReport(by, thread, CreateChatReportRequest.builder().reason("Scam / Fake gig").build());
        ArgumentCaptor<Report> saved = ArgumentCaptor.forClass(Report.class);
        verify(f.reportRepository).save(saved.capture());
        Report r = saved.getValue();
        assertEquals(ReportType.CHAT_REPORT, r.getType());
        assertEquals(by.getId(), r.getReporter().getId());
        assertEquals(about.getId(), r.getTargetUser().getId());
        assertEquals(kind, r.getTargetKind());
        assertEquals(id, r.getTargetId());
        assertEquals(thread, r.getChatThreadId());
        assertNull(r.getJob());
    }

    private static final class Fixture {
        private final StayBookingRepository stays = mock(StayBookingRepository.class);
        private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);

        private int refused(User by, long thread) {
            return assertThrows(ResponseStatusException.class, () ->
                service.createChatReport(by, thread, CreateChatReportRequest.builder().reason("Other").build())).getStatusCode().value();
        }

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
                org.mockito.Mockito.mock(com.wegotcha.backend.repository.PropertyRepository.class), stays, orders);
        }
    }
}
