package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminReminderServiceTest {
    private static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 10, 0, 0);
    private final ReportRepository reports = mock(ReportRepository.class);
    private final GigcoinTopupRequestRepository topups = mock(GigcoinTopupRequestRepository.class);
    private final IdCheckRepository ids = mock(IdCheckRepository.class);
    private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final AdminReminderService service = new AdminReminderService(reports, topups, ids, orders, org.mockito.Mockito.mock(com.wegotcha.backend.repository.StayBookingRepository.class), org.mockito.Mockito.mock(com.wegotcha.backend.repository.JobPostRepository.class), mock(PhoneCodeRepository.class),
        mock(MerchantRepository.class), mock(ServiceProviderRepository.class), mock(PropertyRepository.class),
        mock(PartnerRiderRepository.class), users, notifications);
    private final User admin = User.builder().id(1L).enabled(true).build(), stopped = User.builder().id(2L).enabled(false).build();
    private final List<LocalDateTime> reportedAt = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(users.findByRole(Role.ADMIN)).thenReturn(List.of(admin, stopped));
        when(reports.countWaitingSince(any())).thenAnswer(i -> reportedAt.stream().filter(t -> !t.isAfter(i.getArgument(0))).count());
    }

    private void told(String title, String body, String key) {
        verify(notifications).notify(eq(admin), isNull(), eq(NotificationType.ACCOUNT), eq(title), eq(body), anyString(), eq(key));
        // Every reminder has a Tagalog text.
        assertNotEquals(title, NotificationTl.tl(title));
        assertNotEquals(body, NotificationTl.tl(body));
    }

    @Test
    void nothingWaitingSendsNothing() {
        for (int hour = 0; hour < 24; hour++) service.remind(DAY.withHour(hour));
        verifyNoInteractions(notifications);
    }

    @Test
    void anOldReportGetsLouderAndTenReportsAreOneAlert() {
        LocalDateTime sent = DAY.withHour(15);
        reportedAt.add(sent);
        service.remind(sent.plusDays(3).minusMinutes(1));
        verifyNoInteractions(notifications);
        service.remind(sent.plusDays(3));
        told("Reports still waiting", "1 report is waiting for 3 days or more.", "late-reports:3:2027-01-13");
        service.remind(sent.plusDays(5));
        told("Urgent: old reports", "1 report is waiting for 5 days or more. Answer within 2 days.", "late-reports:5:2027-01-15:pm");
        for (int i = 0; i < 9; i++) reportedAt.add(sent);
        service.remind(sent.plusDays(7));
        told("Reports are overdue", "10 reports are waiting for 7 days or more. We promised an answer within 7 days.", "late-reports:7:2027-01-17:pm");
        verify(notifications, times(3)).notify(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void paymentsAndIdsUseTheirOwnTime() {
        LocalDateTime now = DAY.withHour(16);
        when(topups.countByStatusAndCreatedAtBefore(TopupStatus.PENDING, now.minusHours(6))).thenReturn(2L);
        when(ids.countByStatusAndCreatedAtBefore(IdCheckStatus.PENDING, now.minusHours(20))).thenReturn(1L);
        service.remind(now);
        told("Top-ups still waiting", "2 GigCoin payments are waiting for more than 6 hours.", "late-topups:2027-01-10:pm");
        told("IDs still waiting", "1 ID is waiting for almost a day or more. We tell people it takes about 24 hours.", "late-ids:2027-01-10:pm");
    }

    @Test
    void theSummaryIsForTheMorningAndNamesOnlyWhatWaits() {
        when(reports.countWaitingDisputes()).thenReturn(1L);
        when(reports.countWaitingComplaints()).thenReturn(1L);
        when(topups.countByStatus(TopupStatus.PENDING)).thenReturn(1L);
        when(ids.countByStatus(IdCheckStatus.PENDING)).thenReturn(3L);
        service.remind(DAY.withHour(7));
        service.remind(DAY.withHour(12));
        verifyNoInteractions(notifications);
        service.remind(DAY.withHour(8));
        verify(notifications).notify(eq(admin), isNull(), any(), eq("Waiting for you today"), eq("2 reports, 1 top-up, 3 IDs."),
            eq("/admin?tab=todo"), eq("admin-summary:2027-01-10"));
        verify(notifications, never()).notify(eq(stopped), any(), any(), any(), any(), any(), any());
    }
}
