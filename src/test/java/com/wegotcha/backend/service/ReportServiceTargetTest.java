package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateTargetReportRequest;
import com.wegotcha.backend.dto.ReportDTO;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReportServiceTargetTest {
    private final ReportRepository reports = mock(ReportRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ChatNotificationService notifications = mock(ChatNotificationService.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final ReportService service = new ReportService(reports, users, mock(JobPostRepository.class),
        mock(ApplicationRepository.class), mock(ChatMessageRepository.class), notifications,
        merchants, mock(ServiceProviderRepository.class), mock(PropertyRepository.class),
        mock(com.wegotcha.backend.repository.StayBookingRepository.class), mock(com.wegotcha.backend.repository.MerchantOrderRepository.class));

    private final User reporter = User.builder().id(10L).build();

    @Test
    void theReportedPersonDoesNotLearnWhoReportedThem() {
        Report r = Report.builder().id(1L).reporter(reporter).targetUser(User.builder().id(11L).build()).type(ReportType.USER_REPORT).reason("SPAM").note("He did it to me, Ana").build();
        ReportDTO theirs = service.toDto(r, 11L);
        assertNull(theirs.getReporterId());
        assertNull(theirs.getNote());
        assertNull(theirs.getAppealReason());
        assertEquals("SPAM", theirs.getReason());
        assertEquals(10L, service.toDto(r, 10L).getReporterId());
        // Both people know each other in a gig, and the note is what they answer.
        r.setType(ReportType.GIG_REPORT);
        assertEquals("He did it to me, Ana", service.toDto(r, 11L).getNote());
    }

    private void stubSave() {
        when(reports.save(any(Report.class))).thenAnswer(inv -> {
            Report r = inv.getArgument(0);
            r.setId(5L);
            return r;
        });
    }

    @Test
    void reportUserCreatesPending() {
        stubSave();
        when(users.findById(11L)).thenReturn(Optional.of(User.builder().id(11L).build()));
        when(reports.existsByTypeAndReporterIdAndTargetUserIdAndStatusIn(any(), anyLong(), anyLong(), anyCollection()))
            .thenReturn(false);

        ReportDTO dto = service.createTargetReport(reporter, CreateTargetReportRequest.builder()
            .type("USER_REPORT").targetUserId(11L).reason("HARASSMENT").note("rude chat").build());

        ArgumentCaptor<Report> saved = ArgumentCaptor.forClass(Report.class);
        verify(reports).save(saved.capture());
        assertEquals(ReportType.USER_REPORT, saved.getValue().getType());
        assertEquals(ReportStatus.PENDING, saved.getValue().getStatus());
        assertNull(saved.getValue().getAppealDeadline());
        assertEquals(11L, dto.getTargetUserId());
        verify(notifications, never()).postReportNotice(any(), anyString());
    }

    @Test
    void reportSelfRejected() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.createTargetReport(reporter, CreateTargetReportRequest.builder()
                .targetUserId(10L).reason("SPAM").build()));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        verify(reports, never()).save(any());
    }

    @Test
    void reportDuplicatePendingSameTargetReturns409() {
        when(users.findById(11L)).thenReturn(Optional.of(User.builder().id(11L).build()));
        when(reports.existsByTypeAndReporterIdAndTargetUserIdAndStatusIn(any(), anyLong(), anyLong(), anyCollection()))
            .thenReturn(true);
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.createTargetReport(reporter, CreateTargetReportRequest.builder()
                .targetUserId(11L).reason("SPAM").build()));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
    }

    @Test
    void reportInvalidReasonReturns400() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.createTargetReport(reporter, CreateTargetReportRequest.builder()
                .targetUserId(11L).reason("Something else").build()));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void reportListingRequiresKindAndId() {
        ResponseStatusException noKind = assertThrows(ResponseStatusException.class,
            () -> service.createTargetReport(reporter, CreateTargetReportRequest.builder()
                .type("LISTING_REPORT").targetId(3L).reason("SPAM").build()));
        assertEquals(HttpStatus.BAD_REQUEST, noKind.getStatusCode());

        ResponseStatusException noId = assertThrows(ResponseStatusException.class,
            () -> service.createTargetReport(reporter, CreateTargetReportRequest.builder()
                .type("LISTING_REPORT").targetKind("GIG").reason("SPAM").build()));
        assertEquals(HttpStatus.BAD_REQUEST, noId.getStatusCode());
    }

    @Test
    void reportListingCreatesPendingWithTarget() {
        stubSave();
        Merchant shop = new Merchant();
        shop.setOwner(User.builder().id(77L).build());
        when(merchants.findById(3L)).thenReturn(Optional.of(shop));
        when(reports.existsByTypeAndReporterIdAndTargetKindAndTargetIdAndStatusIn(
            any(), anyLong(), anyString(), anyLong(), anyCollection())).thenReturn(false);

        ReportDTO dto = service.createTargetReport(reporter, CreateTargetReportRequest.builder()
            .targetKind("MERCHANT").targetId(3L).reason("FAKE_LISTING").build());

        assertEquals(ReportType.LISTING_REPORT, dto.getType());
        assertEquals("MERCHANT", dto.getTargetKind());
        assertEquals(3L, dto.getTargetId());
        assertNull(dto.getJobId());
    }

    @Test
    void reportOwnListingRejected() {
        Merchant shop = new Merchant();
        shop.setOwner(reporter);
        when(merchants.findById(3L)).thenReturn(Optional.of(shop));
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.createTargetReport(reporter, CreateTargetReportRequest.builder()
                .targetKind("MERCHANT").targetId(3L).reason("SPAM").build()));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    @Test
    void reportMissingListingNotFound() {
        assertThrows(java.util.NoSuchElementException.class,
            () -> service.createTargetReport(reporter, CreateTargetReportRequest.builder()
                .targetKind("MERCHANT").targetId(999L).reason("SPAM").build()));
    }
}
