package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.MerchantCategory;
import com.wegotcha.backend.domain.ServiceCategory;
import com.wegotcha.backend.domain.ServiceProvider;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.AdminCatalogPartnerDTO;
import com.wegotcha.backend.dto.UpdateCatalogPartnerModerationRequest;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ChatNotificationService;
import com.wegotcha.backend.service.NotificationService;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.service.SystemSettingsService;
import com.wegotcha.backend.common.CurrentUser;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.*;

class AdminControllerTest {
    private final NotificationService notifications = mock(NotificationService.class);

    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final ChatNotificationService chat = mock(ChatNotificationService.class);
    private final GigcoinTopupRequestRepository topups = mock(GigcoinTopupRequestRepository.class);
    private final com.wegotcha.backend.service.GigCoinLedgerService ledger = mock(com.wegotcha.backend.service.GigCoinLedgerService.class);
    private final PartnerRiderRepository riders = mock(PartnerRiderRepository.class);
    private final ReportRepository reports = mock(ReportRepository.class);
    private final com.wegotcha.backend.repository.MerchantOrderRepository orders = mock(com.wegotcha.backend.repository.MerchantOrderRepository.class);

    @Test
    void overviewCountsProblemsAndOrdersThatWait() {
        when(reports.countWaitingDisputes()).thenReturn(4L);
        when(reports.countWaitingComplaints()).thenReturn(5L);
        when(orders.countToCheck()).thenReturn(6L);
        var overview = controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class)).overview();
        assertEquals(4L, overview.getPendingDisputes());
        assertEquals(5L, overview.getPendingComplaints());
        assertEquals(6L, overview.getOrdersToCheck());
    }

    @Test
    void overviewCountsTheTopUpsAndRidersThatWait() {
        when(topups.countByStatus(com.wegotcha.backend.domain.TopupStatus.PENDING)).thenReturn(2L);
        when(riders.countByStatus(com.wegotcha.backend.domain.PartnerRiderStatus.PENDING_ADMIN)).thenReturn(3L);
        var overview = controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class)).overview();
        assertEquals(2L, overview.getPendingTopups());
        assertEquals(3L, overview.getPendingRiders());
    }

    private java.time.LocalDate saveCountFrom(com.wegotcha.backend.domain.SystemSettings saved, String value) {
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.update(any())).thenAnswer(call -> call
            .<java.util.function.UnaryOperator<com.wegotcha.backend.domain.SystemSettings>>getArgument(0).apply(saved));
        var request = new com.wegotcha.backend.dto.UpdateSystemSettingsRequest();
        request.setCountFrom(value);
        return controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), settings)
            .updateSettings(request).getCountFrom();
    }

    @Test
    void countFromIsSetClearedAndLeftAlone() {
        var saved = com.wegotcha.backend.domain.SystemSettings.builder().build();
        assertEquals(java.time.LocalDate.of(2027, 1, 10), saveCountFrom(saved, "2027-01-10"));
        assertEquals(java.time.LocalDate.of(2027, 1, 10), saveCountFrom(saved, null));
        org.junit.jupiter.api.Assertions.assertNull(saveCountFrom(saved, ""));
    }

    @Test
    void countFromRejectsABadDate() {
        var saved = com.wegotcha.backend.domain.SystemSettings.builder().build();
        var error = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> saveCountFrom(saved, "10/01/2027"));
        assertEquals(400, error.getStatusCode().value());
    }

    private Application cancelGigFrom(JobStatus status) {
        JobPost job = JobPost.builder().id(9L).title("Fix the tap").status(status)
            .poster(User.builder().id(21L).firstName("Ana").lastName("Reyes").build()).build();
        Application hired = Application.builder().id(77L).job(job).status(ApplicationStatus.ACCEPTED).build();
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        when(applications.findByJobId(9L)).thenReturn(java.util.List.of(hired));
        controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class)).cancelGig(9L);
        return hired;
    }

    @Test
    void adminCancellingALiveGigTellsTheHiredGigster() {
        Application hired = cancelGigFrom(JobStatus.IN_PROGRESS);
        verify(chat).postGigCancelledNotice(hired, "");
    }

    @Test
    void adminCancellingAGigNobodyAppliedToGivesThePostingCostBack() {
        User poster = User.builder().id(21L).build();
        JobPost job = JobPost.builder().id(9L).title("Fix the tap").status(JobStatus.OPEN).poster(poster).gigPostCost(5).build();
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        when(applications.existsByJobId(9L)).thenReturn(false);
        controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class)).cancelGig(9L);
        verify(ledger).creditUser(eq(poster), eq(5), eq(com.wegotcha.backend.domain.TransactionType.GIG_CANCEL_REFUND), anyString(), eq(job), anyString());
    }

    @Test
    void adminCancellingAGigWithApplicantsKeepsThePostingCost() {
        when(applications.existsByJobId(9L)).thenReturn(true);
        cancelGigFrom(JobStatus.OPEN);
        verifyNoInteractions(ledger);
    }

    @Test
    void aGigCoinAdjustmentHasALimit() {
        AdminController c = controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class));
        for (int amount : new int[]{100_001, -100_001, Integer.MIN_VALUE}) {
            var e = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> c.adjustGigCoins(5L, new com.wegotcha.backend.dto.AdjustGigCoinsRequest(amount, "x")));
            assertEquals(400, e.getStatusCode().value());
        }
        verifyNoInteractions(ledger);
    }

    @Test
    void adminCannotCancelAFinishedGig() {
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> cancelGigFrom(JobStatus.COMPLETED));
        verifyNoInteractions(chat);
    }

    @Test
    void merchantModerationUpdatesVerificationAndActiveState() {
        MerchantRepository merchants = mock(MerchantRepository.class);
        MerchantProductRepository products = mock(MerchantProductRepository.class);
        Merchant merchant = Merchant.builder()
            .id(5L)
            .owner(User.builder().id(12L).email("owner@example.com").firstName("Kai").lastName("Santos").build())
            .name("Kai's Kitchen")
            .categories(java.util.Set.of(MerchantCategory.FOOD))
            .barangay("Bamban")
            .city("Tarlac")
            .isOpen(true)
            .isVerified(false)
            .isActive(true)
            .build();
        when(merchants.findById(5L)).thenReturn(Optional.of(merchant));
        when(merchants.save(merchant)).thenReturn(merchant);
        when(products.countByMerchantId(5L)).thenReturn(3L);
        AdminController controller = controller(merchants, products, mock(ServiceProviderRepository.class),
            mock(ServicePackageRepository.class));
        UpdateCatalogPartnerModerationRequest request = new UpdateCatalogPartnerModerationRequest();
        request.setIsVerified(true);
        request.setIsActive(false);

        AdminCatalogPartnerDTO result = controller.moderateMerchant(5L, request);

        assertEquals(true, merchant.getIsVerified());
        assertEquals(false, merchant.getIsActive());
        assertEquals(3L, result.getCatalogItemCount());
        assertEquals("Kai Santos", result.getOwnerName());
        verify(notifications).notify(eq(merchant.getOwner()), isNull(), eq(NotificationType.ACCOUNT), anyString(),
            anyString(), eq("/merchant-dashboard"), eq("verified-merchant:5"));
    }

    @Test
    void verifyingAnAlreadyVerifiedMerchantDoesNotNotify() {
        MerchantRepository merchants = mock(MerchantRepository.class);
        Merchant merchant = Merchant.builder().id(5L).owner(User.builder().id(12L).build()).name("Kai's Kitchen")
            .categories(java.util.Set.of(MerchantCategory.FOOD)).isVerified(true).isActive(true).build();
        when(merchants.findById(5L)).thenReturn(Optional.of(merchant));
        when(merchants.save(merchant)).thenReturn(merchant);
        AdminController controller = controller(merchants, mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class));
        UpdateCatalogPartnerModerationRequest request = new UpdateCatalogPartnerModerationRequest();
        request.setIsVerified(true);
        request.setIsActive(true);
        controller.moderateMerchant(5L, request);
        request.setIsVerified(false); // un-verifying notifies nobody either
        controller.moderateMerchant(5L, request);
        verifyNoInteractions(notifications);
    }

    @Test
    void serviceProviderModerationUpdatesVerificationAndActiveState() {
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        ServicePackageRepository packages = mock(ServicePackageRepository.class);
        ServiceProvider provider = ServiceProvider.builder()
            .id(7L)
            .owner(User.builder().id(13L).email("provider@example.com").firstName("Sam").lastName("Lee").build())
            .name("Sam's Cleaning")
            .category(ServiceCategory.CLEANING)
            .barangay("Bamban")
            .city("Tarlac")
            .isAvailable(true)
            .isVerified(false)
            .isActive(true)
            .build();
        when(providers.findById(7L)).thenReturn(Optional.of(provider));
        when(providers.save(provider)).thenReturn(provider);
        when(packages.countByProviderId(7L)).thenReturn(2L);
        AdminController controller = controller(mock(MerchantRepository.class),
            mock(MerchantProductRepository.class), providers, packages);
        UpdateCatalogPartnerModerationRequest request = new UpdateCatalogPartnerModerationRequest();
        request.setIsVerified(true);
        request.setIsActive(true);

        AdminCatalogPartnerDTO result = controller.moderateServiceProvider(7L, request);

        assertEquals(true, provider.getIsVerified());
        assertEquals(true, provider.getIsActive());
        assertEquals(2L, result.getCatalogItemCount());
        verify(notifications).notify(eq(provider.getOwner()), isNull(), eq(NotificationType.ACCOUNT), anyString(),
            anyString(), eq("/service-dashboard"), eq("verified-service-provider:7"));
    }

    @Test
    void providerPercentIsSavedWithoutClearingTheFlatField() {
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        ServiceProvider provider = ServiceProvider.builder().id(7L)
            .owner(User.builder().id(13L).email("p@example.com").firstName("Sam").lastName("Lee").build())
            .name("Sam's Cleaning").category(ServiceCategory.CLEANING).barangay("Bamban").city("Tarlac")
            .completionGigCoinsDeduction(4).build();
        when(providers.findById(7L)).thenReturn(Optional.of(provider));
        when(providers.save(provider)).thenReturn(provider);
        AdminController controller = controller(mock(MerchantRepository.class),
            mock(MerchantProductRepository.class), providers, mock(ServicePackageRepository.class));
        var request = new com.wegotcha.backend.dto.UpdateCompletionDeductionRequest();
        request.setCompletionFeePercent(12);

        AdminCatalogPartnerDTO dto = controller.updateServiceProviderCompletionDeduction(7L, request);

        assertEquals(12, dto.getCompletionFeePercent());
        assertEquals(4, dto.getCompletionGigCoinsDeduction());
    }

    @Test
    void settingsPatchSavesTheGigsterFeePercent() {
        SystemSettingsService service = realSettingsService();
        AdminController controller = controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), service);
        assertEquals(10, service.getOrCreate().getGigsterFeePercent());
        var request = new com.wegotcha.backend.dto.UpdateSystemSettingsRequest();
        request.setGigsterFeePercent(15);
        assertEquals(15, controller.updateSettings(request).getGigsterFeePercent());
    }

    @Test
    void qrUrlsMustBeOurUploads() {
        SystemSettingsService service = realSettingsService();
        AdminController controller = controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), service);
        for (String bad : new String[]{"javascript:alert(1)", "https://evil.example/qr.png"}) {
            var gcash = new com.wegotcha.backend.dto.UpdateSystemSettingsRequest();
            gcash.setGcashQrUrl(bad);
            assertEquals(400, org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class, () -> controller.updateSettings(gcash))
                .getStatusCode().value());
            var display = new com.wegotcha.backend.dto.UpdateSystemSettingsRequest();
            display.setDisplayQrUrl(bad);
            assertEquals(400, org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class, () -> controller.updateSettings(display))
                .getStatusCode().value());
        }
    }

    @Test
    void qrUrlsMayBeOmittedOrBlankOrOurs() {
        SystemSettingsService service = realSettingsService();
        AdminController controller = controller(mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), service);
        var request = new com.wegotcha.backend.dto.UpdateSystemSettingsRequest();
        request.setGcashQrUrl("");
        request.setDisplayQrUrl("https://res.cloudinary.com/db0yi0ryw/image/upload/qr.png");
        controller.updateSettings(request);
        controller.updateSettings(new com.wegotcha.backend.dto.UpdateSystemSettingsRequest());
    }

    private SystemSettingsService realSettingsService() {
        SystemSettingsRepository repo = mock(SystemSettingsRepository.class);
        when(repo.findFirstByOrderByIdAsc()).thenAnswer(i -> Optional.of(
            com.wegotcha.backend.domain.SystemSettings.builder().build()));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        return new SystemSettingsService(repo);
    }

    private AdminController controller(MerchantRepository merchants,
                                        MerchantProductRepository products,
                                        ServiceProviderRepository providers,
                                        ServicePackageRepository packages) {
        return controller(merchants, products, providers, packages, mock(SystemSettingsService.class));
    }

    private AdminController controller(MerchantRepository merchants,
                                        MerchantProductRepository products,
                                        ServiceProviderRepository providers,
                                        ServicePackageRepository packages,
                                        SystemSettingsService settings) {
        return controller(merchants, products, providers, packages, settings,
            mock(com.wegotcha.backend.service.AdminAuditService.class));
    }

    private AdminController controller(MerchantRepository merchants,
                                        MerchantProductRepository products,
                                        ServiceProviderRepository providers,
                                        ServicePackageRepository packages,
                                        SystemSettingsService settings,
                                        com.wegotcha.backend.service.AdminAuditService audit) {
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.get()).thenReturn(User.builder().email("admin@example.com").build());
        return new AdminController(
            mock(UserRepository.class),
            jobs,
            applications,
            reports,
            mock(AppealRepository.class),
            chat,
            merchants,
            products,
            providers,
            packages,
            settings,
            ledger,
            mock(com.wegotcha.backend.service.StrikeService.class),
            audit,
            currentUser,
            mock(GigsterServiceRepository.class),
            mock(PropertyRepository.class),
            mock(StayBookingRepository.class),
            mock(GigCoinTransactionRepository.class),
            notifications,
            riders,
            mock(com.wegotcha.backend.repository.IdCheckRepository.class), mock(com.wegotcha.backend.repository.PhoneCodeRepository.class), topups, orders, mock(com.wegotcha.backend.repository.NotificationRepository.class), mock(com.wegotcha.backend.repository.CrashReportRepository.class), mock(com.wegotcha.backend.repository.ChatPhotoRepository.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.SuspensionService.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
    }

    @Test
    void townsInDifferentProvincesAreDifferentPlaces() {
        assertEquals(AdminController.key("San Roque", "Bamban, Tarlac"), AdminController.key("San Roque ", "bamban, tarlac "));
        assertNotEquals(AdminController.key("Santo Niño", "San Jose, Batangas"), AdminController.key("Santo Niño", "San Jose, Nueva Ecija"));
    }
}
