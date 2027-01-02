package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.AdminReportDTO;
import com.wegotcha.backend.dto.ResolveReportRequest;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.AdminAuditService;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminTargetReportTest {
    private final ReportRepository reports = mock(ReportRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final com.wegotcha.backend.service.NotificationService notifications = mock(com.wegotcha.backend.service.NotificationService.class);
    private final AdminController controller = build();

    private AdminController build() {
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.get()).thenReturn(User.builder().email("admin@example.com").build());
        return new AdminController(
            users,
            mock(JobPostRepository.class),
            mock(ApplicationRepository.class),
            reports,
            mock(AppealRepository.class),
            mock(com.wegotcha.backend.service.ChatNotificationService.class),
            mock(MerchantRepository.class),
            mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class),
            mock(ServicePackageRepository.class),
            mock(com.wegotcha.backend.service.SystemSettingsService.class),
            mock(com.wegotcha.backend.service.GigCoinLedgerService.class),
            mock(com.wegotcha.backend.service.StrikeService.class),
            audit,
            currentUser,
            mock(GigsterServiceRepository.class),
            mock(PropertyRepository.class),
            mock(StayBookingRepository.class),
            mock(GigCoinTransactionRepository.class),
            notifications,
            mock(com.wegotcha.backend.repository.PartnerRiderRepository.class),
            mock(com.wegotcha.backend.repository.IdCheckRepository.class), mock(com.wegotcha.backend.repository.PhoneCodeRepository.class), mock(GigcoinTopupRequestRepository.class),
            mock(com.wegotcha.backend.repository.MerchantOrderRepository.class), mock(com.wegotcha.backend.repository.NotificationRepository.class), mock(com.wegotcha.backend.repository.CrashReportRepository.class), mock(com.wegotcha.backend.repository.ChatPhotoRepository.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.SuspensionService.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
    }

    private Report userReport() {
        User target = User.builder().id(11L).enabled(true).tokenVersion(0).build();
        return Report.builder().id(5L).type(ReportType.USER_REPORT).status(ReportStatus.PENDING)
            .reporter(User.builder().id(10L).build()).targetUser(target).reason("SCAM").build();
    }

    @org.junit.jupiter.api.BeforeEach
    void lockedReadsSeeTheSameReport() {
        when(reports.findByIdForUpdate(anyLong())).thenAnswer(i -> reports.findById(i.getArgument(0)));
    }

    @Test
    void adminDismissSetsStatusAndNote() {
        Report report = userReport();
        when(reports.findById(5L)).thenReturn(Optional.of(report));
        ResolveReportRequest req = new ResolveReportRequest();
        req.setAction("DISMISS");
        req.setNote("No violation found");

        AdminReportDTO dto = controller.resolveReport(5L, req);

        assertEquals(ReportStatus.REJECTED, report.getStatus());
        assertEquals("No violation found", report.getAdminNote());
        assertEquals(ReportStatus.REJECTED, dto.getStatus());
        // The person who reported gets the answer the Terms promise, without the admin's private note.
        String body = "We reviewed your report and found no violation.";
        verify(notifications).notify(report.getReporter(), null, com.wegotcha.backend.domain.NotificationType.REPORT, "Report reviewed",
            body, null, "report-reviewed:5");
        assertNotEquals(body, com.wegotcha.backend.service.NotificationTl.tl(body));
    }

    @Test
    void adminResolveWithDisableDisablesTargetAndAudits() {
        Report report = userReport();
        when(reports.findById(5L)).thenReturn(Optional.of(report));
        ResolveReportRequest req = new ResolveReportRequest();
        req.setAction("RESOLVE");
        req.setDisableTarget(true);

        controller.resolveReport(5L, req);

        User target = report.getTargetUser();
        assertEquals(false, target.getEnabled());
        assertEquals(1, target.getTokenVersion());
        verify(users).save(target);
        verify(audit).record(eq("SUSPEND_USER_FROM_REPORT"), eq("USER"), eq(11L), anyString());
        verify(audit).record(eq("RESOLVE_REPORT"), eq("REPORT"), eq(5L), eq("RESOLVE"));
    }

    @Test
    void adminRefundOnTargetReportRejected() {
        when(reports.findById(5L)).thenReturn(Optional.of(userReport()));
        ResolveReportRequest req = new ResolveReportRequest();
        req.setAction("REFUND");
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> controller.resolveReport(5L, req));
    }
}
