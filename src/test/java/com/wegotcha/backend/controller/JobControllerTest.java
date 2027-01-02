package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.CardColor;
import com.wegotcha.backend.domain.CardDesign;
import com.wegotcha.backend.domain.CompensationType;
import com.wegotcha.backend.dto.UpdateJobPostRequest;
import com.wegotcha.backend.domain.GigSourceType;
import com.wegotcha.backend.domain.GigVisibility;
import com.wegotcha.backend.domain.JobCategory;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.JobTiming;
import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.MerchantCategory;
import com.wegotcha.backend.domain.MerchantProduct;
import com.wegotcha.backend.domain.PaymentMethod;
import com.wegotcha.backend.domain.ServiceCategory;
import com.wegotcha.backend.domain.ServicePackage;
import com.wegotcha.backend.domain.ServiceProvider;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.domain.GigsterService;
import com.wegotcha.backend.dto.CreateJobPostRequest;
import com.wegotcha.backend.dto.CreateOrderItemRequest;
import com.wegotcha.backend.dto.CreateServiceGigRequest;
import com.wegotcha.backend.dto.JobPostDTO;
import com.wegotcha.backend.dto.NearbyGigsterDTO;
import com.wegotcha.backend.dto.SearchNearbyGigstersRequest;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ChatNotificationService;
import com.wegotcha.backend.service.GigCoinLedgerService;
import com.wegotcha.backend.service.SystemSettingsService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import com.wegotcha.backend.dto.CreateGigsterBookingRequest;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JobControllerTest {
    @Test
    void applyingPersistsTheApplicationSystemNotice() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        ReportRepository reportRepository = mock(ReportRepository.class);
        ReviewRepository reviewRepository = mock(ReviewRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        ChatNotificationService notifications = mock(ChatNotificationService.class);
        MerchantRepository merchantRepository = mock(MerchantRepository.class);
        MerchantProductRepository merchantProductRepository = mock(MerchantProductRepository.class);
        ServiceProviderRepository serviceProviderRepository = mock(ServiceProviderRepository.class);
        ServicePackageRepository servicePackageRepository = mock(ServicePackageRepository.class);
        JobController controller = new JobController(
            jobRepository, userRepository, applicationRepository, reportRepository, reviewRepository,
            currentUser, notifications, merchantRepository, merchantProductRepository,
            serviceProviderRepository, servicePackageRepository, gigsterServices(),
            mock(SystemSettingsService.class), mock(GigCoinLedgerService.class), mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        User gigster = User.builder().id(15L).firstName("Kai").lastName("Santos").idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();
        JobPost job = JobPost.builder().id(8L).title("Garden cleanup").build();
        when(currentUser.requireNonAdmin()).thenReturn(gigster);
        when(jobRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(job));
        AtomicReference<Application> created = new AtomicReference<>();
        when(applicationRepository.findFirstByJobIdAndApplicantIdAndStatusInOrderByCreatedAtDesc(
            eq(8L), eq(15L), anyCollection())).thenAnswer(invocation -> Optional.ofNullable(created.get()));
        when(applicationRepository.save(any())).thenAnswer(invocation -> {
            Application application = invocation.getArgument(0);
            application.setId(45L);
            created.set(application);
            return application;
        });

        controller.apply(8L, Map.of("pitch", "Available this weekend"));
        controller.apply(8L, Map.of("pitch", "Available this weekend"));

        verify(applicationRepository, times(1)).save(any());
        verify(jobRepository, times(1)).save(job);
        verify(notifications, times(1)).postApplicationNotice(argThat(application ->
            application.getId().equals(45L)
                && application.getApplicant().equals(gigster)
                && application.getJob().equals(job)));
    }

    @Test
    void jobPosterCarriesRealRating() {
        JobController controller = controller(mock(JobPostRepository.class), mock(ServiceProviderRepository.class), mock(CurrentUser.class));
        JobPost job = JobPost.builder().id(8L)
            .poster(User.builder().id(23L).firstName("Ron").ratingAverage(4.75).ratingCount(4).build()).build();

        JobPostDTO dto = controller.toDto(job, null);

        assertEquals(4.75, dto.getPoster().getRatingAverage());
        assertEquals(4, dto.getPoster().getRatingCount());
    }

    @Test
    void adminPostedJobIsHiddenFromNonAdmins() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controller(jobRepository, mock(ServiceProviderRepository.class), currentUser);
        JobPost adminJob = JobPost.builder().id(8L)
            .poster(User.builder().id(1L).role(com.wegotcha.backend.domain.Role.ADMIN).build())
            .build();
        when(jobRepository.findById(8L)).thenReturn(Optional.of(adminJob));
        when(currentUser.getOrNull()).thenReturn(User.builder().id(21L).phone("09170000021").build());

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.get(8L));

        assertEquals(404, error.getStatusCode().value());
    }

    @Test
    void directJobIsHiddenFromUnrelatedViewers() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        ServiceProviderRepository serviceProviderRepository = mock(ServiceProviderRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controller(jobRepository, serviceProviderRepository, currentUser);
        User viewer = User.builder().id(21L).phone("09170000021").build();
        JobPost directJob = JobPost.builder()
            .id(9L)
            .poster(User.builder().id(22L).build())
            .visibility(com.wegotcha.backend.domain.GigVisibility.DIRECT)
            .targetProviderId(11L)
            .build();
        when(jobRepository.findById(9L)).thenReturn(Optional.of(directJob));
        when(currentUser.getOrNull()).thenReturn(viewer);
        when(serviceProviderRepository.existsByIdAndOwnerId(11L, 21L)).thenReturn(false);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.get(9L));

        assertEquals(404, error.getStatusCode().value());
    }

    @Test
    void screeningUnlockIsFreeAndIdempotent() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        MerchantRepository merchantRepository = mock(MerchantRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        User poster = User.builder().id(31L).phone("09170000031").gigCoins(30).firstName("Kai").build();
        JobPost job = JobPost.builder()
            .id(8L)
            .poster(poster)
            .sourceType(GigSourceType.MERCHANT)
            .targetProviderId(7L)
            .isScreened(false)
            .applicantCount(1)
            .build();
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(currentUser.getOrNull()).thenReturn(poster);
        when(jobRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(job));
        when(userRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(poster));
        when(applicationRepository.existsByJobIdAndStatusIn(eq(8L), anyCollection())).thenReturn(true);
        when(merchantRepository.findById(7L)).thenReturn(Optional.of(
            Merchant.builder().id(7L).screeningUnlockCost(12).build()));
        GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
        JobController controller = new JobController(
            jobRepository, userRepository, applicationRepository, mock(ReportRepository.class),
            mock(ReviewRepository.class), currentUser, mock(ChatNotificationService.class),
            merchantRepository, mock(MerchantProductRepository.class), mock(ServiceProviderRepository.class),
            mock(ServicePackageRepository.class), gigsterServices(), mock(SystemSettingsService.class), ledger, mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));

        var firstResponse = controller.screen(8L);
        var secondResponse = controller.screen(8L);

        assertEquals(0, firstResponse.getScreeningFee());
        assertEquals(0, secondResponse.getScreeningFee());
        assertEquals(30, secondResponse.getCurrentBalance());
        assertEquals(true, job.getIsScreened());
        assertEquals(0, job.getScreeningFeePaid());
        verify(ledger, never()).debitUser(any(), anyInt(), any(), any(), any(), any());
        verify(jobRepository, times(1)).save(job);
    }

    @Test
    void screeningUnlockRejectsGigsWithoutApplicantsWithoutCharging() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        User poster = User.builder().id(31L).phone("09170000031").gigCoins(30).build();
        JobPost job = JobPost.builder()
            .id(8L)
            .poster(poster)
            .sourceType(GigSourceType.STANDARD)
            .isScreened(false)
            .build();
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(jobRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(job));
        when(userRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(poster));
        when(applicationRepository.existsByJobIdAndStatusIn(eq(8L), anyCollection())).thenReturn(false);
        GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
        JobController controller = new JobController(
            jobRepository, userRepository, applicationRepository, mock(ReportRepository.class),
            mock(ReviewRepository.class), currentUser, mock(ChatNotificationService.class),
            mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), gigsterServices(),
            mock(SystemSettingsService.class), ledger, mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.screen(8L));

        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(ledger);
        verify(jobRepository, never()).save(job);
    }

    @Test
    void serviceGigTargetsProviderAndCreatesInvitationAtPackageRate() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        ServiceProviderRepository serviceProviderRepository = mock(ServiceProviderRepository.class);
        ChatNotificationService notifications = mock(ChatNotificationService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        User poster = User.builder().id(31L).phone("09170000031").gigCoins(2).firstName("Kai").build();
        User providerOwner = User.builder().id(41L).firstName("Sam").gigCoins(100).build();
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(currentUser.getOrNull()).thenReturn(poster);
        when(userRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(poster));
        when(userRepository.save(poster)).thenReturn(poster);
        ServicePackage servicePackage = ServicePackage.builder()
            .id(75L).name("Deep cleaning").rate(450.0).isActive(true).build();
        ServiceProvider provider = ServiceProvider.builder()
            .id(12L).owner(providerOwner).name("Sam's Cleaning").category(ServiceCategory.CLEANING)
            .isAvailable(true).isVerified(true).isActive(true).packages(java.util.List.of(servicePackage)).build();
        when(serviceProviderRepository.findWithPackagesById(12L)).thenReturn(Optional.of(provider));
        when(jobRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.isServicesEnabled()).thenReturn(true);
        when(settings.getStandardGigPostCost()).thenReturn(1);
        GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
        JobController controller = new JobController(
            jobRepository, userRepository, applicationRepository, mock(ReportRepository.class),
            mock(ReviewRepository.class), currentUser, notifications, mock(MerchantRepository.class),
            mock(MerchantProductRepository.class), serviceProviderRepository, mock(ServicePackageRepository.class),
            gigsterServices(), settings, ledger, mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        CreateServiceGigRequest request = new CreateServiceGigRequest();
        request.setProviderId(12L);
        request.setPackageIds(java.util.List.of(75L));
        request.setPaymentMethods(java.util.List.of(PaymentMethod.CASH));
        request.setBarangay("Bamban");
        request.setCity("Tarlac");
        request.setTiming(JobTiming.FLEXIBLE);

        controller.createFromService(request);

        org.mockito.ArgumentCaptor<JobPost> savedJob = org.mockito.ArgumentCaptor.forClass(JobPost.class);
        verify(jobRepository).save(savedJob.capture());
        JobPost job = savedJob.getValue();
        assertEquals(GigSourceType.SERVICE, job.getSourceType());
        assertEquals(GigVisibility.DIRECT, job.getVisibility());
        assertEquals(12L, job.getTargetProviderId());
        assertEquals(450.0, job.getAmount());
        assertFalse(job.getIsNegotiable());
        assertEquals(0, job.getGigPostCost());
        org.mockito.Mockito.verifyNoInteractions(ledger); // booking is free for the client
        org.mockito.ArgumentCaptor<Application> savedApplication = org.mockito.ArgumentCaptor.forClass(Application.class);
        verify(applicationRepository).save(savedApplication.capture());
        assertEquals(providerOwner, savedApplication.getValue().getApplicant());
        assertEquals(ApplicationStatus.INVITED, savedApplication.getValue().getStatus());
        verify(notifications).postDirectServiceRequestNotice(savedApplication.getValue());
        assertFalse(job.getOrderItems().isEmpty());
        assertEquals(JobCategory.CLEANING, job.getCategory());
        assertEquals(JobStatus.OPEN, job.getStatus());
    }

    @Test
    void inactivePackageReportedBeforeCoinCheck() {
        CurrentUser currentUser = mock(CurrentUser.class);
        UserRepository userRepository = mock(UserRepository.class);
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        User poster = User.builder().id(31L).phone("09170000031").gigCoins(0).build();
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(userRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(poster));
        ServicePackage inactive = ServicePackage.builder().id(75L).name("Deep cleaning").rate(450.0).isActive(false).build();
        ServiceProvider provider = ServiceProvider.builder().id(12L).owner(User.builder().id(41L).build())
            .name("Sam's Cleaning").category(ServiceCategory.CLEANING).isAvailable(true).isVerified(true).isActive(true)
            .packages(java.util.List.of(inactive)).build();
        when(providers.findWithPackagesById(12L)).thenReturn(Optional.of(provider));
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.isServicesEnabled()).thenReturn(true);
        when(settings.getStandardGigPostCost()).thenReturn(1);
        GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
        when(ledger.debitUser(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any()))
            .thenThrow(new com.wegotcha.backend.exception.InsufficientGigCoinsException(0, 1));
        JobController controller = new JobController(mock(JobPostRepository.class), userRepository,
            mock(ApplicationRepository.class), mock(ReportRepository.class), mock(ReviewRepository.class), currentUser,
            mock(ChatNotificationService.class), mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            providers, mock(ServicePackageRepository.class), gigsterServices(), settings, ledger,
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        CreateServiceGigRequest request = new CreateServiceGigRequest();
        request.setProviderId(12L);
        request.setPackageIds(java.util.List.of(75L));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.createFromService(request));

        assertEquals(409, error.getStatusCode().value());
        assertEquals("A selected service package is unavailable", error.getReason());
    }

    private static Merchant merchantWith(Double lat, Double lng) {
        return Merchant.builder().id(7L).name("Kai's Kitchen").owner(User.builder().id(32L).build())
            .lat(lat).lng(lng).categories(java.util.Set.of(MerchantCategory.FOOD))
            .isOpen(true).isVerified(true).isActive(true)
            .products(java.util.List.of(MerchantProduct.builder().id(55L).name("Rice").price(10.0).inStock(true).build()))
            .build();
    }

    @Test
    void normalGigJsonHasNoRemovedKeys() throws Exception {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        JobController controller = controller(jobRepository, mock(ServiceProviderRepository.class), mock(CurrentUser.class));
        JobPost job = JobPost.builder().id(8L).poster(User.builder().id(22L).build()).build();

        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
            .readTree(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
                .writeValueAsString(controller.toDto(job, User.builder().id(21L).phone("09170000021").build())));

        assertFalse(json.has("tricycleMode"));
        assertFalse(json.has("pickup"));
        assertFalse(json.has("dispatchStage"));
    }

    @Test
    void mineListsAllOwnGigs() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controller(jobRepository, mock(ServiceProviderRepository.class), currentUser);
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(21L).phone("09170000021").build());
        when(jobRepository.findByPosterId(eq(21L), any())).thenReturn(org.springframework.data.domain.Page.empty());

        controller.mine(0, 20);
        verify(jobRepository).findByPosterId(eq(21L), any());
    }

    @Test
    void searchWithinADistancePagesOnlyWhatIsNearAndNeverSendsThePin() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controller(jobRepository, mock(ServiceProviderRepository.class), currentUser);
        when(currentUser.getOrNull()).thenReturn(User.builder().id(40L).homeLat(15.275).homeLng(120.565).build());
        User poster = User.builder().id(21L).firstName("Ron").build();
        List<JobPost> open = new java.util.ArrayList<>();
        for (long i = 1; i <= 3; i++) open.add(JobPost.builder().id(i).poster(poster).locationLat(15.285).locationLng(120.565).build());
        open.add(JobPost.builder().id(4L).poster(poster).locationLat(15.40).locationLng(120.565).build());
        open.add(JobPost.builder().id(5L).poster(poster).build());
        when(jobRepository.searchOpenJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), any(), any()))
            .thenReturn(new org.springframework.data.domain.PageImpl<>(open));

        var first = controller.search(null, null, null, null, null, null, null, null, 3.0, null, 0, 2, false);
        var second = controller.search(null, null, null, null, null, null, null, null, 3.0, null, 1, 2, false);
        var any = controller.search(null, null, null, null, null, null, null, null, null, null, 0, 20, false);

        when(jobRepository.searchOpenJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), any(), any()))
            .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(open.get(4), open.get(3), open.get(1), open.get(0))));
        var nearest = controller.search(null, null, null, null, null, null, null, null, null, "nearest", 0, 3, false);
        assertEquals(List.of(2L, 1L, 4L), nearest.getContent().stream().map(JobPostDTO::getId).toList());
        assertEquals(4, nearest.getTotalElements());

        assertEquals(List.of(1L, 2L), first.getContent().stream().map(JobPostDTO::getId).toList());
        assertEquals(List.of(3L), second.getContent().stream().map(JobPostDTO::getId).toList());
        assertEquals(3, first.getTotalElements());
        assertEquals(1.0, first.getContent().get(0).getDistanceKm());
        assertNull(first.getContent().get(0).getLocation());
        assertEquals(5, any.getContent().size());
        assertEquals(false, any.getContent().get(4).getHasPlace());
    }

    @Test
    void searchPassesScheduleNegotiableAndNowToRepository() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controller(jobRepository, mock(ServiceProviderRepository.class), currentUser);
        when(jobRepository.searchOpenJobs(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), any(), any()))
            .thenReturn(org.springframework.data.domain.Page.empty());

        controller.search(null, null, null, null, null, null, java.util.List.of(JobTiming.URGENT), true, null, null, 0, 20, false);
        controller.search(null, null, null, null, null, null, java.util.List.of(), null, null, null, 0, 20, false);

        verify(jobRepository).searchOpenJobs(eq(""), isNull(), eq(""), eq(""), isNull(), isNull(),
            eq(java.util.List.of(JobTiming.URGENT)), eq(true), any(java.time.LocalDateTime.class), isNull(), isNull(), eq(false), eq(0.0), eq(0.0), eq(1.0), eq(JobPostRepository.ANYWHERE), isNull(),
            any());
        // An empty schedule list means "any schedule", not "no schedule".
        verify(jobRepository).searchOpenJobs(eq(""), isNull(), eq(""), eq(""), isNull(), isNull(),
            isNull(), isNull(), any(java.time.LocalDateTime.class), isNull(), isNull(), eq(false), eq(0.0), eq(0.0), eq(1.0), eq(JobPostRepository.ANYWHERE), isNull(),
            any());
    }

    @Test
    void applicantCountExcludesCancelledPitches() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, applicationRepository, mock(UserRepository.class),
            currentUser, mock(SystemSettingsService.class));
        JobPost job = JobPost.builder().id(9L).poster(User.builder().id(22L).build())
            .visibility(GigVisibility.PUBLIC).status(JobStatus.OPEN).build();
        when(jobRepository.findById(9L)).thenReturn(Optional.of(job));
        when(applicationRepository.countByJobId(9L)).thenReturn(2L);
        when(applicationRepository.countByJobIdAndStatusNotIn(9L,
            java.util.List.of(ApplicationStatus.CANCELLED, ApplicationStatus.REJECTED))).thenReturn(1L);

        assertEquals(1, controller.get(9L).getApplicantCount());
    }

    @Test
    void onlyThePosterSeesAndAnswersStillNeedHelp() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, mock(ApplicationRepository.class), mock(UserRepository.class),
            currentUser, mock(SystemSettingsService.class));
        User poster = User.builder().id(22L).build(), other = User.builder().id(15L).build();
        JobPost job = JobPost.builder().id(9L).poster(poster).visibility(GigVisibility.PUBLIC).status(JobStatus.OPEN)
            .stillOpenAskedAt(java.time.LocalDateTime.now()).build();
        when(jobRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(job));

        assertNull(controller.toDto(job, other).getOwnerPrompt());
        assertEquals("STILL_NEEDED", controller.toDto(job, poster).getOwnerPrompt());

        when(currentUser.requireNonAdmin()).thenReturn(other);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> controller.stillOpen(9L)).getStatusCode().value());
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        controller.stillOpen(9L);
        assertNull(job.getStillOpenAskedAt());

        job.setNoApplicantsAt(java.time.LocalDateTime.now());
        assertEquals("NO_APPLICANTS", controller.toDto(job, poster).getOwnerPrompt());

        job.setStatus(JobStatus.CANCELLED);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> controller.stillOpen(9L)).getStatusCode().value());
    }

    @Test
    void quoteBelowMinimumGigRateIsRefused() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.getMinGigRate()).thenReturn(20);
        JobController controller = controllerWith(jobRepository, applicationRepository, mock(UserRepository.class), currentUser, settings);
        JobPost job = JobPost.builder().id(8L).poster(User.builder().id(22L).build())
            .visibility(GigVisibility.PUBLIC).status(JobStatus.OPEN).build();
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(15L).idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build());
        when(jobRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(job));
        when(applicationRepository.findFirstByJobIdAndApplicantIdAndStatusInOrderByCreatedAtDesc(any(), any(), anyCollection()))
            .thenReturn(Optional.empty());
        when(applicationRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.apply(8L, Map.of("pitch", "hi", "quoteAmount", "19")));
        assertEquals(400, error.getStatusCode().value());
        assertEquals("Your price must be between \u20b120 and \u20b11,000,000", error.getReason());
        controller.apply(8L, Map.of("pitch", "hi", "quoteAmount", "20"));
    }

    @Test
    void secondOpenBookingOfSameServiceIsRefused() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        GigsterServiceRepository services = mock(GigsterServiceRepository.class);
        User poster = User.builder().id(21L).phone("09170000021").homeLat(15.274).homeLng(120.566).build();
        User gigster = User.builder().id(30L).firstName("Ron").lastName("Cruz").idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).gigCoins(100).build();
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(userRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(gigster));
        when(services.findByOwnerIdOrderBySortOrderAscIdAsc(30L)).thenReturn(java.util.List.of(
            GigsterService.builder().id(5L).owner(gigster).name("Linis").skill(JobCategory.CLEANING).rate(300.0).build(),
            GigsterService.builder().id(6L).owner(gigster).name("Ayos").skill(JobCategory.HOME_REPAIR).rate(400.0).build()));
        JobPost open = JobPost.builder().id(27L).poster(poster).targetGigsterId(30L).status(JobStatus.OPEN)
            .orderItems(new java.util.ArrayList<>(java.util.List.of(new com.wegotcha.backend.domain.OrderItem(5L, "Linis", 1, 300.0, null))))
            .build();
        when(jobRepository.findByPosterIdAndTargetGigsterIdAndStatusIn(eq(21L), eq(30L), anyCollection()))
            .thenReturn(java.util.List.of(open));
        JobController controller = new JobController(
            jobRepository, userRepository, applicationRepository, mock(ReportRepository.class), mock(ReviewRepository.class),
            currentUser, mock(ChatNotificationService.class), mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), services,
            feeSettings(), mock(GigCoinLedgerService.class),
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.createFromGigster(booking(5L)));
        assertEquals(409, error.getStatusCode().value());
        assertEquals("You already have an open booking for this service with Ron Cruz", error.getReason());
        // The kind of gig follows the service that was booked, not the first one the gigster listed.
        assertEquals(JobCategory.HOME_REPAIR, controller.createFromGigster(booking(6L)).getCategory());
        verify(jobRepository, times(1)).save(any());
        // The gigster row is locked before the duplicate check, so a second tap waits for the first booking.
        InOrder order = inOrder(userRepository, jobRepository);
        order.verify(userRepository).findByIdForUpdate(30L);
        order.verify(jobRepository).findByPosterIdAndTargetGigsterIdAndStatusIn(eq(21L), eq(30L), anyCollection());
    }

    @Test
    void inviteToDirectBookingIsRefused() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, mock(ApplicationRepository.class),
            mock(UserRepository.class), currentUser, mock(SystemSettingsService.class));
        JobPost direct = JobPost.builder().id(27L).poster(User.builder().id(21L).phone("09170000021").build())
            .visibility(GigVisibility.DIRECT).targetGigsterId(30L).status(JobStatus.OPEN).build();
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(21L).phone("09170000021").build());
        when(jobRepository.findByIdForUpdate(27L)).thenReturn(Optional.of(direct));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.inviteGigster(27L, Map.of("id", 31L)));

        assertEquals(400, error.getStatusCode().value());
        assertEquals("You can't invite gigsters to a direct booking", error.getReason());
    }

    @Test
    void inviteToPastDueGigIsRefused() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, mock(ApplicationRepository.class),
            mock(UserRepository.class), currentUser, mock(SystemSettingsService.class));
        JobPost pastDue = JobPost.builder().id(26L).poster(User.builder().id(21L).phone("09170000021").build())
            .scheduledAt(java.time.LocalDateTime.now().minusHours(2)).status(JobStatus.OPEN).build();
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(21L).phone("09170000021").build());
        when(jobRepository.findByIdForUpdate(26L)).thenReturn(Optional.of(pastDue));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.inviteGigster(26L, Map.of("id", 31L)));

        assertEquals(409, error.getStatusCode().value());
    }

    @Test
    void nearbyMatchesBarangayAndCity() {
        UserRepository userRepository = mock(UserRepository.class);
        JobController controller = controllerWith(mock(JobPostRepository.class), mock(ApplicationRepository.class),
            userRepository, mock(CurrentUser.class), mock(SystemSettingsService.class));
        User near = User.builder().id(31L).firstName("Near").barangay("Anupul").city("Bamban").build();
        when(userRepository.findNearbyByBarangayAndCity("Anupul", "Bamban", -1L, false))
            .thenReturn(java.util.List.of(near));

        var response = controller.searchNearbyGigsters(nearbyTextRequest("Anupul", "Bamban"));

        assertEquals(java.util.List.of(31L),
            response.getGigsters().stream().map(NearbyGigsterDTO::getId).toList());
    }

    @Test
    void nearbyUsesCallerBarangayWhenRequestIsBlank() {
        UserRepository userRepository = mock(UserRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(mock(JobPostRepository.class), mock(ApplicationRepository.class),
            userRepository, currentUser, mock(SystemSettingsService.class));
        User caller = User.builder().id(21L).phone("09170000021").barangay("Anupul").city("Bamban").build();
        User legacy = User.builder().id(34L).firstName("Old").barangay("Anupul").city("Bamban").build();
        when(currentUser.getOrNull()).thenReturn(caller);
        when(userRepository.findNearbyByBarangayAndCity("Anupul", "Bamban", 21L, false))
            .thenReturn(java.util.List.of(legacy));

        var response = controller.searchNearbyGigsters(new SearchNearbyGigstersRequest());

        assertEquals(1, response.getCount());
    }

    @Test
    void nearbyReturnsEveryoneWhenAnyLocation() {
        UserRepository userRepository = mock(UserRepository.class);
        JobController controller = controllerWith(mock(JobPostRepository.class), mock(ApplicationRepository.class),
            userRepository, mock(CurrentUser.class), mock(SystemSettingsService.class));
        when(userRepository.findNearbyByBarangayAndCity("", "", -1L, true))
            .thenReturn(java.util.List.of(User.builder().id(31L).build(), User.builder().id(32L).build()));
        SearchNearbyGigstersRequest req = new SearchNearbyGigstersRequest();
        req.setAnyLocation(true);

        assertEquals(2, controller.searchNearbyGigsters(req).getCount());
    }

    @Test
    void aProfileLinkOpensStoreOwnersTooButNotAdminsOrClosedAccounts() {
        UserRepository users = mock(UserRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        ReviewRepository reviews = mock(ReviewRepository.class);
        MerchantRepository merchants = mock(MerchantRepository.class);
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        com.wegotcha.backend.service.BlockService blocks = mock(com.wegotcha.backend.service.BlockService.class);
        JobController controller = new JobController(mock(JobPostRepository.class), users, mock(ApplicationRepository.class),
            mock(ReportRepository.class), reviews, currentUser, mock(ChatNotificationService.class), merchants,
            mock(MerchantProductRepository.class), providers, mock(ServicePackageRepository.class), gigsterServices(),
            mock(SystemSettingsService.class), mock(GigCoinLedgerService.class), mock(com.wegotcha.backend.service.LowBalanceNotifier.class),
            mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class),
            blocks, com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        User viewer = User.builder().id(9L).build();
        when(currentUser.getOrNull()).thenReturn(viewer);
        for (long id = 1; id <= 5; id++) {
            User u = User.builder().id(id).firstName("Ana").lastName("Cruz").enabled(id != 2)
                .role(id == 3 ? com.wegotcha.backend.domain.Role.ADMIN : com.wegotcha.backend.domain.Role.USER).build();
            when(users.findById(id)).thenReturn(Optional.of(u));
        }
        when(merchants.findByOwnerId(4L)).thenReturn(Optional.of(Merchant.builder().id(1L).build()));
        when(providers.findByOwnerId(5L)).thenReturn(Optional.of(ServiceProvider.builder().id(1L).build()));
        when(users.findById(6L)).thenReturn(Optional.empty());

        // 4 owns a store and 5 a service: people who see them on a gig or in a chat can open their profile.
        for (long id : new long[] {1, 4, 5}) assertEquals("Ana Cruz", controller.gigster(id).getFullName());
        verify(blocks).hideIfBlocked(viewer, 1L);
        when(reviews.findPersonal(eq(1L), any())).thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(
            com.wegotcha.backend.domain.Review.builder().id(3L).reviewer(viewer).revieweeId(1L).rating(5).comment("Good").build())));
        assertEquals("Good", controller.gigsterReviews(1L).getContent().get(0).getComment());
        for (long hidden : new long[] {2, 3, 6}) {
            assertEquals(404, assertThrows(ResponseStatusException.class, () -> controller.gigster(hidden)).getStatusCode().value());
            assertEquals(404, assertThrows(ResponseStatusException.class, () -> controller.gigsterReviews(hidden)).getStatusCode().value());
        }
    }

    @Test
    void createGigCopiesHomePin() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, mock(ApplicationRepository.class),
            mock(UserRepository.class), currentUser, mock(SystemSettingsService.class));
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(21L).phone("09170000021")
            .firstName("Jonel").lastName("Ramos").homeLat(15.274).homeLng(120.566).build());

        controller.create(gigRequest(null, null));

        ArgumentCaptor<JobPost> saved = ArgumentCaptor.forClass(JobPost.class);
        verify(jobRepository).save(saved.capture());
        assertEquals(15.274, saved.getValue().getLocationLat());
        assertEquals(120.566, saved.getValue().getLocationLng());
    }

    @Test
    void createGigUsesRequestPin() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, mock(ApplicationRepository.class),
            mock(UserRepository.class), currentUser, mock(SystemSettingsService.class));
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(21L).phone("09170000021")
            .firstName("Jonel").lastName("Ramos").homeLat(15.274).homeLng(120.566).build());

        controller.create(gigRequest(15.30, 120.60));

        ArgumentCaptor<JobPost> saved = ArgumentCaptor.forClass(JobPost.class);
        verify(jobRepository).save(saved.capture());
        assertEquals(15.30, saved.getValue().getLocationLat());
    }

    @Test
    void createGigSavesAndReturnsCardColor() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, mock(ApplicationRepository.class),
            mock(UserRepository.class), currentUser, mock(SystemSettingsService.class));
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(21L).phone("09170000021")
            .firstName("Jonel").lastName("Ramos").homeLat(15.274).homeLng(120.566).build());
        CreateJobPostRequest purple = gigRequest(null, null);
        purple.setCardColor(CardColor.PURPLE);
        purple.setCardDesign(CardDesign.HILLS);

        assertEquals(CardColor.PURPLE, controller.create(purple).getCardColor());
        assertNull(controller.create(gigRequest(null, null)).getCardColor());

        ArgumentCaptor<JobPost> saved = ArgumentCaptor.forClass(JobPost.class);
        verify(jobRepository, times(2)).save(saved.capture());
        assertEquals(CardColor.PURPLE, saved.getAllValues().get(0).getCardColor());
        assertEquals(CardDesign.HILLS, saved.getAllValues().get(0).getCardDesign());
        assertEquals(CardDesign.HILLS, controller.create(purple).getCardDesign());
        assertNull(saved.getAllValues().get(1).getCardDesign());
        assertNull(saved.getAllValues().get(1).getCardColor());
    }

    @Test
    void unknownCardColorIsRefused() {
        assertThrows(com.fasterxml.jackson.databind.exc.InvalidFormatException.class, () ->
            new com.fasterxml.jackson.databind.ObjectMapper().readValue("{\"cardColor\":\"GOLD\"}", CreateJobPostRequest.class));
    }

    @Test
    void gigPhotosKeepTheirOrder() throws Exception {
        var order = JobPost.class.getDeclaredField("images").getAnnotation(jakarta.persistence.OrderColumn.class);
        assertNotNull(order);
        assertEquals("image_order", order.name());
    }

    @Test
    void openGigWithoutVenueIsValid() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        JobController controller = controllerWith(jobRepository, mock(ApplicationRepository.class),
            mock(UserRepository.class), currentUser, mock(SystemSettingsService.class));
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(21L).phone("09170000021").build());

        controller.create(gigRequest(null, null));

        ArgumentCaptor<JobPost> saved = ArgumentCaptor.forClass(JobPost.class);
        verify(jobRepository).save(saved.capture());
        assertNull(saved.getValue().getLocationLat());
        assertNull(saved.getValue().getLocationLng());
    }

    @Test
    void gigsterBookingDefaultsToHomePin() {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        GigsterServiceRepository services = mock(GigsterServiceRepository.class);
        User poster = User.builder().id(21L).phone("09170000021").homeLat(15.274).homeLng(120.566).build();
        User gigster = User.builder().id(30L).firstName("Ron").lastName("Cruz").idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).gigCoins(100).build();
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(currentUser.getOrNull()).thenReturn(poster);
        when(userRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(gigster));
        when(services.findByOwnerIdOrderBySortOrderAscIdAsc(30L)).thenReturn(java.util.List.of(
            GigsterService.builder().id(5L).owner(gigster).name("Linis").skill(JobCategory.CLEANING).rate(300.0).build()));
        JobController controller = new JobController(
            jobRepository, userRepository, mock(ApplicationRepository.class), mock(ReportRepository.class),
            mock(ReviewRepository.class), currentUser, mock(ChatNotificationService.class),
            mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), services,
            feeSettings(), mock(GigCoinLedgerService.class),
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));

        controller.createFromGigster(booking(5L));

        ArgumentCaptor<JobPost> saved = ArgumentCaptor.forClass(JobPost.class);
        verify(jobRepository).save(saved.capture());
        assertEquals(15.274, saved.getValue().getLocationLat());
    }

    @Test
    void jobDtoHidesLocationFromStranger() {
        JobController controller = controllerWith(mock(JobPostRepository.class), mock(ApplicationRepository.class),
            mock(UserRepository.class), mock(CurrentUser.class), mock(SystemSettingsService.class));
        User poster = User.builder().id(21L).phone("09170000021").firstName("Jonel").lastName("Ramos").build();
        JobPost job = JobPost.builder().id(9L).title("Fix the tap").poster(poster)
            .barangay("Anupul").city("Bamban").locationLat(15.274).locationLng(120.566)
            .status(JobStatus.OPEN).build();

        JobPostDTO strangerView = controller.toDto(job, User.builder().id(40L).build());
        JobPostDTO posterView = controller.toDto(job, poster);

        assertNull(strangerView.getLocation());
        assertNotNull(posterView.getLocation());
    }

    @Test
    void strangerSeesAWholeKmDistanceButNoPin() {
        JobController controller = controllerWith(mock(JobPostRepository.class), mock(ApplicationRepository.class),
            mock(UserRepository.class), mock(CurrentUser.class), mock(SystemSettingsService.class));
        User poster = User.builder().id(21L).phone("09170000021").firstName("Jonel").lastName("Ramos").build();
        JobPost job = JobPost.builder().id(9L).title("Fix the tap").poster(poster)
            .barangay("Anupul").city("Bamban").locationLat(15.274).locationLng(120.566)
            .status(JobStatus.OPEN).build();
        User viewer = User.builder().id(40L).homeLat(15.2812).homeLng(120.566).build();

        JobPostDTO dto = controller.toDto(job, viewer);
        assertEquals(1.0, dto.getDistanceKm());
        assertNull(dto.getLocation());
        assertNull(controller.toDto(job, null).getDistanceKm());
    }

    @Test
    void venueVisibleToAcceptedApplicant() {
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        JobController controller = controllerWith(mock(JobPostRepository.class), applicationRepository,
            mock(UserRepository.class), mock(CurrentUser.class), mock(SystemSettingsService.class));
        User poster = User.builder().id(21L).phone("09170000021").firstName("Jonel").lastName("Ramos").build();
        User accepted = User.builder().id(40L).build();
        JobPost job = JobPost.builder().id(9L).title("Fix the tap").poster(poster)
            .barangay("Anupul").city("Bamban").locationLat(15.274).locationLng(120.566)
            .acceptedApplicationId(77L).status(JobStatus.OPEN).build();
        when(applicationRepository.findById(77L)).thenReturn(Optional.of(
            Application.builder().id(77L).job(job).applicant(accepted)
                .status(com.wegotcha.backend.domain.ApplicationStatus.ACCEPTED).build()));

        assertNotNull(controller.toDto(job, accepted).getLocation());
        assertNull(controller.toDto(job, User.builder().id(41L).build()).getLocation());
    }

    @Test
    void venueOnlyAfterAccept() {
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        JobController controller = controller(mock(JobPostRepository.class), providers, mock(CurrentUser.class));
        User poster = User.builder().id(21L).phone("09170000021").firstName("Jonel").lastName("Ramos").build();
        User gigster = User.builder().id(40L).build();
        User providerOwner = User.builder().id(50L).build();
        JobPost booking = JobPost.builder().id(9L).title("Clown for a party").poster(poster)
            .barangay("Anupul").city("Bamban").locationLat(15.274).locationLng(120.566)
            .targetGigsterId(40L).targetProviderId(12L).status(JobStatus.OPEN).build();
        when(providers.existsByIdAndOwnerId(12L, 50L)).thenReturn(true);

        assertNull(controller.toDto(booking, gigster).getLocation(), "booked gigster before accepting");
        assertNull(controller.toDto(booking, providerOwner).getLocation(), "provider owner before accepting");
        assertNull(controller.toDto(booking, null).getLocation(), "guest");
        assertNotNull(controller.toDto(booking, poster).getLocation(), "poster");
    }

    @Test
    void jobDtoCarriesTargetGigsterId() {
        JobController controller = controller(mock(JobPostRepository.class), mock(ServiceProviderRepository.class), mock(CurrentUser.class));
        User poster = User.builder().id(21L).phone("09170000021").firstName("Jonel").lastName("Ramos").build();
        JobPost booking = JobPost.builder().id(9L).title("Clown for a party").poster(poster)
            .barangay("Anupul").city("Bamban").targetGigsterId(40L).status(JobStatus.OPEN).build();
        assertEquals(40L, controller.toDto(booking, poster).getTargetGigsterId());
    }

    private JobController rulesController(User poster, JobPostRepository jobs) {
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(poster);
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.getMinGigRate()).thenReturn(20);
        when(settings.isMerchantsEnabled()).thenReturn(true);
        return controllerWith(jobs, mock(ApplicationRepository.class), mock(UserRepository.class), cu, settings);
    }

    private static void assertBadRequest(String message, org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(400, e.getStatusCode().value());
        assertEquals(message, e.getReason());
    }

    @Test
    void gigBelowMinimumIsRefused() {
        CreateJobPostRequest r = gigRequest(null, null);
        r.setAmount(5.0);
        assertBadRequest("The minimum gig rate is 20",
            () -> rulesController(User.builder().id(21L).phone("09170000021").build(), mock(JobPostRepository.class)).create(r));
    }

    @Test
    void gigAboveMaximumIsRefused() {
        CreateJobPostRequest r = gigRequest(null, null);
        r.setAmount(1_000_001.0);
        assertBadRequest("Amount must be at most ₱1,000,000",
            () -> rulesController(User.builder().id(21L).phone("09170000021").build(), mock(JobPostRepository.class)).create(r));
    }

    @Test
    void gigWithNoFixedPlaceDoesNotTakeTheHomePin() {
        User poster = User.builder().id(21L).phone("09170000021").homeLat(15.27).homeLng(120.56).build();
        CreateJobPostRequest r = gigRequest(null, null);
        r.setNoVenue(true);
        JobPostRepository jobs = mock(JobPostRepository.class);
        rulesController(poster, jobs).create(r);
        ArgumentCaptor<JobPost> saved = ArgumentCaptor.forClass(JobPost.class);
        verify(jobs).save(saved.capture());
        assertNull(saved.getValue().getLocationLat());
        assertNull(saved.getValue().getLocationLng());
    }

    @Test
    void landmarkIsOnlyForThoseWhoSeeThePin() {
        JobController controller = controller(mock(JobPostRepository.class), mock(ServiceProviderRepository.class), mock(CurrentUser.class));
        User poster = User.builder().id(21L).phone("09170000021").firstName("Jonel").lastName("Ramos").build();
        JobPost gig = JobPost.builder().id(9L).title("Linis").poster(poster).landmark("Green gate")
            .barangay("Anupul").city("Bamban").status(JobStatus.OPEN).build();
        assertEquals("", controller.toDto(gig, null).getLandmark(), "guest");
        assertEquals("", controller.toDto(gig, User.builder().id(40L).build()).getLandmark(), "someone browsing");
        assertEquals("Green gate", controller.toDto(gig, poster).getLandmark(), "poster");
        gig.setVisibility(com.wegotcha.backend.domain.GigVisibility.DIRECT);
        assertEquals("", controller.toDto(gig, User.builder().id(40L).build()).getLandmark(), "booked but not accepted yet");
    }

    @Test
    void scheduledGigNeedsDate() {
        CreateJobPostRequest r = gigRequest(null, null);
        r.setTiming(JobTiming.SCHEDULED);
        assertBadRequest("Pick a date and time.",
            () -> rulesController(User.builder().id(21L).phone("09170000021").build(), mock(JobPostRepository.class)).create(r));
    }

    @Test
    void scheduledGigInPastIsRefused() {
        CreateJobPostRequest r = gigRequest(null, null);
        r.setTiming(JobTiming.SCHEDULED);
        r.setScheduledAt(com.wegotcha.backend.common.ManilaTime.now().minusDays(1));
        assertBadRequest("Cannot schedule a gig in the past.",
            () -> rulesController(User.builder().id(21L).phone("09170000021").build(), mock(JobPostRepository.class)).create(r));
    }

    @Test
    void scheduledGigInFutureIsAccepted() {
        CreateJobPostRequest r = gigRequest(null, null);
        r.setTiming(JobTiming.SCHEDULED);
        java.time.LocalDateTime when = com.wegotcha.backend.common.ManilaTime.now().plusDays(1);
        r.setScheduledAt(when);
        JobPostRepository jobs = mock(JobPostRepository.class);
        rulesController(User.builder().id(21L).phone("09170000021").build(), jobs).create(r);
        ArgumentCaptor<JobPost> saved = ArgumentCaptor.forClass(JobPost.class);
        verify(jobs).save(saved.capture());
        assertEquals(JobTiming.SCHEDULED, saved.getValue().getTiming());
        assertEquals(when, saved.getValue().getScheduledAt());
    }

    private static final String PAST = "Cannot schedule a gig in the past.";

    @Test
    void scheduledServiceBookingInPastIsRefused() {
        User poster = User.builder().id(31L).phone("09170000031").gigCoins(5).build();
        ServicePackage pkg = ServicePackage.builder().id(75L).name("Deep cleaning").rate(450.0).isActive(true).build();
        ServiceProvider provider = ServiceProvider.builder().id(12L).owner(User.builder().id(41L).build())
            .name("Sam's Cleaning").category(ServiceCategory.CLEANING).isAvailable(true).isVerified(true).isActive(true)
            .packages(List.of(pkg)).build();
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        when(providers.findWithPackagesById(12L)).thenReturn(Optional.of(provider));
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(poster);
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.isServicesEnabled()).thenReturn(true);
        JobController c = new JobController(mock(JobPostRepository.class), mock(UserRepository.class),
            mock(ApplicationRepository.class), mock(ReportRepository.class), mock(ReviewRepository.class), cu,
            mock(ChatNotificationService.class), mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            providers, mock(ServicePackageRepository.class), gigsterServices(), settings, mock(GigCoinLedgerService.class),
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        CreateServiceGigRequest r = new CreateServiceGigRequest();
        r.setProviderId(12L);
        r.setPackageIds(List.of(75L));
        r.setPaymentMethods(List.of(PaymentMethod.CASH));
        r.setBarangay("Bamban");
        r.setCity("Tarlac");
        r.setTiming(JobTiming.SCHEDULED);
        r.setScheduledAt(com.wegotcha.backend.common.ManilaTime.now().minusDays(1));
        assertBadRequest(PAST, () -> c.createFromService(r));
    }

    @Test
    void scheduledGigsterBookingInPastIsRefused() {
        UserRepository users = mock(UserRepository.class);
        CurrentUser cu = mock(CurrentUser.class);
        GigsterServiceRepository services = mock(GigsterServiceRepository.class);
        User poster = User.builder().id(21L).phone("09170000021").build();
        User gigster = User.builder().id(30L).firstName("Ron").lastName("Cruz").idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();
        when(cu.requireNonAdmin()).thenReturn(poster);
        when(users.findByIdForUpdate(30L)).thenReturn(Optional.of(gigster));
        when(services.findByOwnerIdOrderBySortOrderAscIdAsc(30L)).thenReturn(List.of(
            GigsterService.builder().id(5L).owner(gigster).name("Linis").skill(JobCategory.CLEANING).rate(300.0).build()));
        JobController c = new JobController(mock(JobPostRepository.class), users, mock(ApplicationRepository.class),
            mock(ReportRepository.class), mock(ReviewRepository.class), cu, mock(ChatNotificationService.class),
            mock(MerchantRepository.class), mock(MerchantProductRepository.class), mock(ServiceProviderRepository.class),
            mock(ServicePackageRepository.class), services, mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class), mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        var r = booking(5L);
        r.setTiming(JobTiming.SCHEDULED);
        r.setScheduledAt(com.wegotcha.backend.common.ManilaTime.now().minusDays(1));
        assertBadRequest(PAST, () -> c.createFromGigster(r));
    }

    @Test
    void editingBookingWithoutChangingAmountSkipsMinimumCheck() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost gig = editableGig(poster, 0);
        gig.setAmount(15.0); // direct bookings can total less than the minimum gig rate
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(gig));
        UpdateJobPostRequest r = editRequest();
        r.setAmount(15.0);
        r.setDescription("Please bring your own ladder");
        rulesController(poster, jobs).update(9L, r);
        assertEquals("Please bring your own ladder", gig.getDescription());
        assertEquals(15.0, gig.getAmount());
    }

    @Test
    void partnerServiceBookingKeepsItsFixedPrice() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost gig = editableGig(poster, 0);
        gig.setSourceType(GigSourceType.SERVICE);
        gig.setCompensationType(CompensationType.FIXED);
        gig.setAmount(800.0);
        gig.setIsNegotiable(false);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(gig));
        UpdateJobPostRequest lower = editRequest();
        lower.setAmount(400.0);
        assertConflict("This service has a fixed price", () -> rulesController(poster, jobs).update(9L, lower));
        UpdateJobPostRequest r = editRequest();
        r.setAmount(800.0);
        r.setCompensationType(CompensationType.HOURLY);
        r.setIsNegotiable(true);
        r.setDescription("Second floor");
        rulesController(poster, jobs).update(9L, r);
        assertEquals("Second floor", gig.getDescription());
        assertEquals(800.0, gig.getAmount());
        assertEquals(CompensationType.FIXED, gig.getCompensationType());
        assertFalse(gig.getIsNegotiable());
    }

    @Test
    void editingBookingAmountStillChecked() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost gig = editableGig(poster, 0);
        gig.setAmount(15.0);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(gig));
        UpdateJobPostRequest low = editRequest();
        low.setAmount(5.0);
        assertBadRequest("The minimum gig rate is 20", () -> rulesController(poster, jobs).update(9L, low));
        UpdateJobPostRequest high = editRequest();
        high.setAmount(1e9);
        assertBadRequest("Amount must be at most ₱1,000,000", () -> rulesController(poster, jobs).update(9L, high));
        assertEquals(15.0, gig.getAmount());
    }

    @Test
    void completingCompletedGigIsIdempotentWithoutSecondPayout() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.COMPLETED);
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        UserRepository users = mock(UserRepository.class);
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(poster);
        when(cu.getOrNull()).thenReturn(poster);
        JobController c = controllerWith(jobs, mock(ApplicationRepository.class), users, cu, mock(SystemSettingsService.class));
        JobPostDTO dto = c.complete(9L, null);
        assertEquals(JobStatus.COMPLETED, dto.getStatus());
        verify(jobs, never()).save(any());
        verifyNoInteractions(users); // no completed-gig counters bumped, no payout path
    }

    @Test
    void applyToInProgressGigIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        assertConflict("This gig is no longer open", () -> stateController(job, User.builder().id(40L).build()).apply(9L, null));
    }

    @Test
    void editKeepingPastScheduleIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(editableGig(poster, 0)));
        UpdateJobPostRequest r = editRequest();
        r.setTiming(JobTiming.SCHEDULED);
        r.setScheduledAt(com.wegotcha.backend.common.ManilaTime.now().minusHours(2));
        assertBadRequest("Cannot schedule a gig in the past.", () -> rulesController(poster, jobs).update(9L, r));
    }

    @Test
    void editBelowMinimumIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(editableGig(poster, 0)));
        UpdateJobPostRequest r = editRequest();
        r.setAmount(5.0);
        assertBadRequest("The minimum gig rate is 20", () -> rulesController(poster, jobs).update(9L, r));
    }

    @Test
    void editWithoutCardColorKeepsTheOldOne() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost gig = editableGig(poster, 0);
        gig.setCardColor(CardColor.PINK);
        gig.setCardDesign(CardDesign.ICONS);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(gig));
        rulesController(poster, jobs).update(9L, editRequest()); // older app versions send no color
        assertEquals(CardColor.PINK, gig.getCardColor());
        assertEquals(CardDesign.ICONS, gig.getCardDesign());
        UpdateJobPostRequest blue = editRequest();
        blue.setCardColor(CardColor.BLUE);
        blue.setCardDesign(CardDesign.PAPER);
        rulesController(poster, jobs).update(9L, blue);
        assertEquals(CardColor.BLUE, gig.getCardColor());
        assertEquals(CardDesign.PAPER, gig.getCardDesign());
    }

    private static UpdateJobPostRequest editRequest() {
        UpdateJobPostRequest r = new UpdateJobPostRequest();
        r.setTitle("New title"); r.setDescription("New desc"); r.setCategory(JobCategory.CLEANING);
        r.setCompensationType(CompensationType.FIXED); r.setAmount(99.0);
        r.setPaymentMethods(List.of(PaymentMethod.CASH));
        r.setTiming(JobTiming.FLEXIBLE);
        return r;
    }

    private JobController editController(JobPostRepository jobs, User poster) {
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(currentUser.getOrNull()).thenReturn(poster);
        return controllerWith(jobs, mock(ApplicationRepository.class), mock(UserRepository.class), currentUser,
            mock(SystemSettingsService.class));
    }

    private static JobPost editableGig(User poster, int applicants) {
        return JobPost.builder().id(9L).title("Fix the tap").poster(poster).barangay("Anupul").city("Bamban")
            .locationLat(15.274).locationLng(120.566).applicantCount(applicants).status(JobStatus.OPEN).build();
    }

    private JobPost gigWithStatus(User poster, JobStatus status) {
        return JobPost.builder().id(9L).title("Fix the tap").poster(poster).status(status).applicantCount(0).build();
    }

    private JobController stateController(JobPost job, User actor) {
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        UserRepository users = mock(UserRepository.class);
        when(users.findByIdForUpdate(any())).thenReturn(Optional.empty());
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(actor);
        when(cu.getOrNull()).thenReturn(actor);
        return controllerWith(jobs, mock(ApplicationRepository.class), users, cu, mock(SystemSettingsService.class));
    }

    private static void assertConflict(String message, org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(409, e.getStatusCode().value());
        assertEquals(message, e.getReason());
    }

    @Test
    void completeOpenGigIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.OPEN);
        assertConflict("Only a gig in progress can be completed", () -> stateController(job, poster).complete(9L, null));
        assertEquals(JobStatus.OPEN, job.getStatus());
    }

    @Test
    void completeCancelledGigIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.CANCELLED);
        assertConflict("Only a gig in progress can be completed", () -> stateController(job, poster).complete(9L, null));
    }

    @Test
    void completeInProgressGigWorks() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        job.setArrivedAt(com.wegotcha.backend.common.ManilaTime.now());
        stateController(job, poster).complete(9L, null);
        assertEquals(JobStatus.COMPLETED, job.getStatus());
    }

    @Test
    void completeAcceptedDirectBookingWorks() {
        // respond-invitation accept hires the provider, which leaves a direct booking IN_PROGRESS.
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        job.setArrivedAt(com.wegotcha.backend.common.ManilaTime.now());
        job.setSourceType(com.wegotcha.backend.domain.GigSourceType.SERVICE);
        job.setVisibility(com.wegotcha.backend.domain.GigVisibility.DIRECT);
        job.setTargetProviderId(12L);
        job.setAcceptedApplicationId(77L);
        stateController(job, poster).complete(9L, null);
        assertEquals(JobStatus.COMPLETED, job.getStatus());
    }

    @Test
    void cancelCompletedGigIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.COMPLETED);
        assertConflict("This gig can no longer be cancelled", () -> stateController(job, poster).cancel(9L, null));
        assertEquals(JobStatus.COMPLETED, job.getStatus());
    }

    @Test
    void cancelInProgressGigStillWorks() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        stateController(job, poster).cancel(9L, null);
        assertEquals(JobStatus.CANCELLED, job.getStatus());
    }

    @Test
    void cancellingTellsTheHiredGigster() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        Application hired = Application.builder().id(77L).job(job).status(ApplicationStatus.ACCEPTED).build();
        ApplicationRepository apps = mock(ApplicationRepository.class);
        when(apps.findByJobId(9L)).thenReturn(List.of(hired));
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(poster);
        ChatNotificationService chat = mock(ChatNotificationService.class);
        new JobController(jobs, mock(UserRepository.class), apps, mock(ReportRepository.class), mock(ReviewRepository.class),
            cu, chat, mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), gigsterServices(),
            mock(SystemSettingsService.class), mock(GigCoinLedgerService.class),
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class)).cancel(9L, null);

        verify(chat).postGigCancelledNotice(hired, "");
    }

    private GigCoinLedgerService cancelServiceBooking(JobStatus status) {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, status);
        job.setSourceType(com.wegotcha.backend.domain.GigSourceType.SERVICE);
        job.setTargetProviderId(12L);
        job.setGigPostCost(25);
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        ApplicationRepository apps = mock(ApplicationRepository.class);
        when(apps.existsByJobId(9L)).thenReturn(true); // the provider's INVITED request
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(poster);
        GigCoinLedgerService ledger = mock(GigCoinLedgerService.class);
        new JobController(jobs, mock(UserRepository.class), apps, mock(ReportRepository.class), mock(ReviewRepository.class),
            cu, mock(ChatNotificationService.class), mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), gigsterServices(),
            mock(SystemSettingsService.class), ledger,
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class)).cancel(9L, null);
        return ledger;
    }

    @Test
    void cancelServiceBookingNobodyAcceptedRefundsThePostingCost() {
        GigCoinLedgerService ledger = cancelServiceBooking(JobStatus.OPEN);
        org.mockito.Mockito.verify(ledger).creditUser(any(), org.mockito.ArgumentMatchers.eq(25), any(), any(), any(), any());
    }

    @Test
    void cancelAcceptedServiceBookingDoesNotRefund() {
        GigCoinLedgerService ledger = cancelServiceBooking(JobStatus.IN_PROGRESS);
        org.mockito.Mockito.verify(ledger, org.mockito.Mockito.never()).creditUser(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any());
    }

    @Test
    void applyToCancelledGigIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.CANCELLED);
        assertConflict("This gig is no longer open", () -> stateController(job, User.builder().id(40L).build()).apply(9L, null));
    }

    @Test
    void editCancelledGigIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.CANCELLED);
        assertConflict("Only an open gig can be edited", () -> stateController(job, poster).update(9L, editRequest()));
    }

    @Test
    void editGigChangesVenueBeforeApplicants() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost job = editableGig(poster, 0);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        UpdateJobPostRequest r = editRequest();
        r.setLocationLat(15.3); r.setLocationLng(120.6);

        editController(jobs, poster).update(9L, r);

        assertEquals(15.3, job.getLocationLat());
        assertEquals(120.6, job.getLocationLng());
    }

    @Test
    void editGigNoVenueClearsIt() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost job = editableGig(poster, 0);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        UpdateJobPostRequest r = editRequest();
        r.setNoVenue(true);

        editController(jobs, poster).update(9L, r);

        assertNull(job.getLocationLat());
        assertNull(job.getLocationLng());
    }

    @Test
    void editGigWithoutVenueFieldsKeepsIt() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost job = editableGig(poster, 3);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));

        editController(jobs, poster).update(9L, editRequest());

        assertEquals(15.274, job.getLocationLat());
        assertEquals(120.566, job.getLocationLng());
    }

    @Test
    void editGigVenueRefusedAfterApplicants() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobPost job = editableGig(poster, 1);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        UpdateJobPostRequest r = editRequest();
        r.setLocationLat(15.3); r.setLocationLng(120.6);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> editController(jobs, poster).update(9L, r));

        assertEquals(409, e.getStatusCode().value());
        assertEquals(15.274, job.getLocationLat());
    }

    @Test
    void venueHiddenAfterHiredGigsterWithdraws() {
        ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        JobController controller = controllerWith(mock(JobPostRepository.class), applicationRepository,
            mock(UserRepository.class), mock(CurrentUser.class), mock(SystemSettingsService.class));
        User poster = User.builder().id(21L).phone("09170000021").firstName("Jonel").lastName("Ramos").build();
        User withdrawn = User.builder().id(40L).build();
        JobPost job = JobPost.builder().id(9L).title("Fix the tap").poster(poster)
            .barangay("Anupul").city("Bamban").locationLat(15.274).locationLng(120.566)
            .acceptedApplicationId(77L).status(JobStatus.OPEN).build();
        when(applicationRepository.findById(77L)).thenReturn(Optional.of(
            Application.builder().id(77L).job(job).applicant(withdrawn)
                .status(com.wegotcha.backend.domain.ApplicationStatus.CANCELLED).build()));

        assertNull(controller.toDto(job, withdrawn).getLocation());
    }

    private static SearchNearbyGigstersRequest nearbyTextRequest(String barangay, String city) {
        SearchNearbyGigstersRequest req = new SearchNearbyGigstersRequest();
        req.setBarangay(barangay);
        req.setCity(city);
        return req;
    }

    private static CreateJobPostRequest gigRequest(Double lat, Double lng) {
        CreateJobPostRequest req = new CreateJobPostRequest();
        req.setTitle("Linis ng bintana");
        req.setDescription("Clean the windows");
        req.setCategory(JobCategory.CLEANING);
        req.setCompensationType(CompensationType.FIXED);
        req.setAmount(500.0);
        req.setPaymentMethods(java.util.List.of(PaymentMethod.CASH));
        req.setBarangay("Anupul");
        req.setCity("Bamban");
        req.setTiming(JobTiming.FLEXIBLE);
        req.setLocationLat(lat);
        req.setLocationLng(lng);
        return req;
    }

    private static com.wegotcha.backend.dto.CreateGigsterBookingRequest booking(Long serviceId) {
        var req = new com.wegotcha.backend.dto.CreateGigsterBookingRequest();
        req.setGigsterId(30L);
        req.setServiceIds(java.util.List.of(serviceId));
        req.setPaymentMethods(java.util.List.of(PaymentMethod.CASH));
        req.setBarangay("Anupul");
        req.setCity("Bamban");
        req.setTiming(JobTiming.FLEXIBLE);
        return req;
    }

    private JobController controllerWith(JobPostRepository jobRepository, ApplicationRepository applicationRepository,
                                         UserRepository userRepository, CurrentUser currentUser, SystemSettingsService settings) {
        return new JobController(
            jobRepository, userRepository, applicationRepository, mock(ReportRepository.class), mock(ReviewRepository.class),
            currentUser, mock(ChatNotificationService.class), mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), gigsterServices(),
            settings, mock(GigCoinLedgerService.class),  mock(com.wegotcha.backend.service.LowBalanceNotifier.class),
            new com.wegotcha.backend.service.JobCompletionService(jobRepository, userRepository, mock(MerchantRepository.class), mock(ServiceProviderRepository.class), mock(GigCoinLedgerService.class), settings, mock(ApplicationRepository.class)), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
    }

    private JobController controller(JobPostRepository jobRepository, ServiceProviderRepository serviceProviderRepository,
                                     CurrentUser currentUser) {
        return new JobController(
            jobRepository,
            mock(UserRepository.class),
            mock(ApplicationRepository.class),
            mock(ReportRepository.class),
            mock(ReviewRepository.class),
            currentUser,
            mock(ChatNotificationService.class),
            mock(MerchantRepository.class),
            mock(MerchantProductRepository.class),
            serviceProviderRepository,
            mock(ServicePackageRepository.class),
            gigsterServices(),
            mock(SystemSettingsService.class),
            mock(GigCoinLedgerService.class), mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
    }

    private static GigsterServiceRepository gigsterServices() {
        GigsterServiceRepository repo = mock(GigsterServiceRepository.class);
        when(repo.findByOwnerIdOrderBySortOrderAscIdAsc(any())).thenReturn(java.util.List.of());
        when(repo.findByOwnerIdInAndIsActiveTrueOrderBySortOrderAscIdAsc(any())).thenReturn(java.util.List.of());
        return repo;
    }

    @Test
    void serviceOwnerWithSameIdCannotCompleteMerchantGig() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        User stranger = User.builder().id(40L).build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        job.setSourceType(GigSourceType.MERCHANT);
        job.setTargetProviderId(7L);
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        when(providers.existsByIdAndOwnerId(7L, 40L)).thenReturn(true); // owns service provider #7
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(stranger);
        JobController c = controller(jobs, providers, cu);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> c.complete(9L, null));
        assertEquals(403, e.getStatusCode().value());
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());
    }

    private JobController blockedController(JobPostRepository jobs, UserRepository users, User actor) {
        return blockedController(jobs, users, mock(ApplicationRepository.class), actor);
    }

    private JobController blockedController(JobPostRepository jobs, UserRepository users, ApplicationRepository apps, User actor) {
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(actor);
        when(cu.getOrNull()).thenReturn(actor);
        com.wegotcha.backend.service.BlockService blocks = mock(com.wegotcha.backend.service.BlockService.class);
        when(blocks.isBlocked(any(), any())).thenReturn(true);
        when(blocks.blockedEitherWay(any())).thenReturn(java.util.Set.of(32L));
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND)).when(blocks).hideIfBlocked(any(), any());
        return new JobController(jobs, users, apps, mock(ReportRepository.class), mock(ReviewRepository.class),
            cu, mock(ChatNotificationService.class), mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), gigsterServices(),
            mock(SystemSettingsService.class), mock(GigCoinLedgerService.class),
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), blocks, com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
    }

    private static SystemSettingsService feeSettings() {
        SystemSettingsService s = mock(SystemSettingsService.class);
        when(s.getOrCreate()).thenReturn(com.wegotcha.backend.domain.SystemSettings.builder().build()); // 10 percent
        return s;
    }

    private com.wegotcha.backend.service.LowBalanceNotifier lowBalance = mock(com.wegotcha.backend.service.LowBalanceNotifier.class);

    /** Gigster with 'coins' GigCoins and 'open' unfinished direct bookings; returns the status of booking it. */
    private boolean gigsterIdVerified = true;

    private Object bookGigster(int coins, long open) {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        GigsterServiceRepository services = mock(GigsterServiceRepository.class);
        User poster = User.builder().id(21L).phone("09170000021").homeLat(15.274).homeLng(120.566).build();
        User gigster = User.builder().id(30L).firstName("Ron").lastName("Cruz").idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).gigCoins(coins).build();
        if (!gigsterIdVerified) gigster.setIdVerifiedAt(null);
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(currentUser.getOrNull()).thenReturn(poster);
        when(userRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(gigster));
        com.wegotcha.backend.service.OpenFees openFees = mock(com.wegotcha.backend.service.OpenFees.class);
        when(openFees.of(30L, 0L)).thenReturn(open * 30);
        when(services.findByOwnerIdOrderBySortOrderAscIdAsc(30L)).thenReturn(java.util.List.of(
            GigsterService.builder().id(5L).owner(gigster).name("Linis").skill(JobCategory.CLEANING).rate(300.0).build()));
        JobController controller = new JobController(
            jobRepository, userRepository, mock(ApplicationRepository.class), mock(ReportRepository.class),
            mock(ReviewRepository.class), currentUser, mock(ChatNotificationService.class),
            mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), services,
            feeSettings(), mock(GigCoinLedgerService.class), lowBalance,
            mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class),
            mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), openFees, org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        try {
            controller.createFromGigster(booking(5L));
            return 200;
        } catch (ResponseStatusException e) {
            assertEquals("This gigster can't take bookings right now", e.getReason());
            return e.getStatusCode().value();
        }
    }

    @Test
    void aGigsterWithoutAVerifiedIdCannotBeBookedAndIsTold() {
        gigsterIdVerified = false;
        assertEquals(409, bookGigster(100, 0));
        verify(lowBalance).idNeeded(any(User.class), eq("A customer tried to book you"));
        gigsterIdVerified = true;
        assertEquals(200, bookGigster(100, 0));
    }

    @Test
    void applyingNeedsAVerifiedId() {
        CurrentUser cu = mock(CurrentUser.class);
        JobPostRepository jobs = mock(JobPostRepository.class);
        ApplicationRepository applications = mock(ApplicationRepository.class);
        when(cu.requireNonAdmin()).thenReturn(User.builder().id(15L).build());
        when(jobs.findByIdForUpdate(8L)).thenReturn(Optional.of(JobPost.builder().id(8L).poster(User.builder().id(22L).build())
            .visibility(GigVisibility.PUBLIC).status(JobStatus.OPEN).build()));
        when(applications.findFirstByJobIdAndApplicantIdAndStatusInOrderByCreatedAtDesc(any(), any(), anyCollection())).thenReturn(Optional.empty());
        JobController controller = controllerWith(jobs, applications, mock(UserRepository.class), cu, feeSettings());
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.apply(8L, null));
        assertEquals(403, e.getStatusCode().value());
        verify(applications, never()).save(any());
    }

    @Test
    void gigsterBookingRefusedBelowFeeAndNotified() {
        assertEquals(409, bookGigster(29, 0));
        verify(lowBalance).refused(any(User.class), eq("bookings"), eq("A customer tried to book you"));
    }

    @Test
    void gigsterBookingCountsTheirOtherOpenWork() {
        assertEquals(409, bookGigster(59, 1)); // 10% of 300 + 30 for the other gig
        assertEquals(200, bookGigster(60, 1));
        verify(lowBalance, times(1)).refused(any(User.class), eq("bookings"), any());
    }

    /** Provider owner with 'coins'; the new booking is 450 at 10 percent = 45, plus the open amounts' fees. */
    private int bookService(int coins, long openFee) {
        JobPostRepository jobRepository = mock(JobPostRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        ServiceProviderRepository providers = mock(ServiceProviderRepository.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        User poster = User.builder().id(31L).phone("09170000031").gigCoins(5).firstName("Kai").build();
        User providerOwner = User.builder().id(41L).gigCoins(coins).build();
        when(currentUser.requireNonAdmin()).thenReturn(poster);
        when(currentUser.getOrNull()).thenReturn(poster);
        when(userRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(poster));
        when(userRepository.save(poster)).thenReturn(poster);
        ServiceProvider provider = ServiceProvider.builder().id(12L).owner(providerOwner).name("Sam's Cleaning")
            .category(ServiceCategory.CLEANING).isAvailable(true).isVerified(true).isActive(true)
            .packages(java.util.List.of(ServicePackage.builder().id(75L).name("Deep").rate(450.0).isActive(true).build())).build();
        when(providers.findWithPackagesById(12L)).thenReturn(Optional.of(provider));
        com.wegotcha.backend.service.OpenFees openFees = mock(com.wegotcha.backend.service.OpenFees.class);
        when(openFees.of(41L, 0L)).thenReturn(openFee);
        when(jobRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.isServicesEnabled()).thenReturn(true);
        when(settings.getStandardGigPostCost()).thenReturn(0);
        JobController controller = new JobController(
            jobRepository, userRepository, mock(ApplicationRepository.class), mock(ReportRepository.class),
            mock(ReviewRepository.class), currentUser, mock(ChatNotificationService.class),
            mock(MerchantRepository.class), mock(MerchantProductRepository.class), providers,
            mock(ServicePackageRepository.class), gigsterServices(), settings, mock(GigCoinLedgerService.class), lowBalance,
            mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class),
            mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), openFees, org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));
        CreateServiceGigRequest request = new CreateServiceGigRequest();
        request.setProviderId(12L);
        request.setPackageIds(java.util.List.of(75L));
        request.setPaymentMethods(java.util.List.of(PaymentMethod.CASH));
        request.setBarangay("Bamban");
        request.setCity("Tarlac");
        request.setTiming(JobTiming.FLEXIBLE);
        try {
            controller.createFromService(request);
            return 200;
        } catch (ResponseStatusException e) {
            assertEquals("This service provider can't take bookings right now", e.getReason());
            return e.getStatusCode().value();
        }
    }

    @Test
    void serviceBookingRefusedWhenProviderCannotCoverItAndOpenBookings() {
        assertEquals(409, bookService(44, 0));
        verify(lowBalance).refused(any(User.class), eq("bookings"), eq("A customer tried to book Sam's Cleaning"));
    }

    @Test
    void serviceBookingCountsTheOwnersOtherOpenWork() {
        // new 45 + 21 for other open work = 66
        assertEquals(409, bookService(65, 21));
        assertEquals(200, bookService(66, 21));
    }

    @Test
    void gigsterBookingBetweenBlockedUsersIsRefused() {
        User client = User.builder().id(21L).phone("09170000021").build();
        UserRepository users = mock(UserRepository.class);
        when(users.findByIdForUpdate(40L)).thenReturn(Optional.of(User.builder().id(40L).build()));
        CreateGigsterBookingRequest req = new CreateGigsterBookingRequest();
        req.setGigsterId(40L);
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> blockedController(mock(JobPostRepository.class), users, client).createFromGigster(req));
        assertEquals(403, e.getStatusCode().value());
    }

    @Test
    void inviteBlockedGigsterIsRefused() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(gigWithStatus(poster, JobStatus.OPEN)));
        UserRepository users = mock(UserRepository.class);
        when(users.findById(40L)).thenReturn(Optional.of(User.builder().id(40L).build()));
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> blockedController(jobs, users, poster).inviteGigster(9L, java.util.Map.of("id", 40L)));
        assertEquals(403, e.getStatusCode().value());
    }

    @Test
    void nearbyGigstersHidesBlockedUsers() {
        UserRepository users = mock(UserRepository.class);
        when(users.findNearbyByBarangayAndCity("", "", 21L, true))
            .thenReturn(java.util.List.of(User.builder().id(31L).build(), User.builder().id(32L).build()));
        SearchNearbyGigstersRequest req = new SearchNearbyGigstersRequest();
        req.setAnyLocation(true);
        var response = blockedController(mock(JobPostRepository.class), users, User.builder().id(21L).phone("09170000021").build())
            .searchNearbyGigsters(req);
        assertEquals(1, response.getCount());
        assertEquals(31L, response.getGigsters().get(0).getId());
    }

    @Test
    void blockedPostersGigReadsAsMissing() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findById(9L)).thenReturn(Optional.of(gigWithStatus(poster, JobStatus.OPEN)));
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> blockedController(jobs, mock(UserRepository.class), User.builder().id(40L).build()).get(9L));
        assertEquals(404, e.getStatusCode().value());
    }

    @Test
    void posterStillSeesOwnGigWhenBlocked() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findById(9L)).thenReturn(Optional.of(gigWithStatus(poster, JobStatus.OPEN)));
        assertEquals(9L, blockedController(jobs, mock(UserRepository.class), poster).get(9L).getId());
    }

    @Test
    void applicantStillSeesGigAfterBlock() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findById(9L)).thenReturn(Optional.of(gigWithStatus(poster, JobStatus.IN_PROGRESS)));
        ApplicationRepository apps = mock(ApplicationRepository.class);
        when(apps.existsByJobIdAndApplicantId(9L, 40L)).thenReturn(true);
        assertEquals(9L, blockedController(jobs, mock(UserRepository.class), apps, User.builder().id(40L).build())
            .get(9L).getId());
    }

    @Test
    void standardGigWithErrandsCategoryRejected() {
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(User.builder().id(1L).phone("09170000001").build());
        JobController c = controller(mock(JobPostRepository.class), mock(ServiceProviderRepository.class), cu);
        CreateJobPostRequest req = new CreateJobPostRequest();
        req.setCategory(JobCategory.ERRANDS_DELIVERY);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> c.create(req));
        assertEquals(400, e.getStatusCode().value());
        assertEquals(JobController.ERRANDS_MSG, e.getReason());
    }

    @Test
    void bookingAServiceWithNoSkillIsOther() {
        assertEquals(JobCategory.OTHER, JobController.categoryOf(java.util.stream.Stream.of(GigsterService.builder().id(1L).build())));
    }

    @Test
    void completingTellsTheHiredGigsterOnce() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        job.setArrivedAt(com.wegotcha.backend.common.ManilaTime.now());
        job.setAcceptedApplicationId(77L);
        JobPostRepository jobs = mock(JobPostRepository.class);
        when(jobs.findByIdForUpdate(9L)).thenReturn(Optional.of(job));
        Application hired = Application.builder().id(77L).job(job).status(ApplicationStatus.ACCEPTED).applicant(User.builder().id(5L).build()).build();
        ApplicationRepository apps = mock(ApplicationRepository.class);
        when(apps.findById(77L)).thenReturn(Optional.of(hired));
        CurrentUser cu = mock(CurrentUser.class);
        when(cu.requireNonAdmin()).thenReturn(poster);
        ChatNotificationService chat = mock(ChatNotificationService.class);
        JobController c = new JobController(jobs, mock(UserRepository.class), apps, mock(ReportRepository.class), mock(ReviewRepository.class),
            cu, chat, mock(MerchantRepository.class), mock(MerchantProductRepository.class),
            mock(ServiceProviderRepository.class), mock(ServicePackageRepository.class), gigsterServices(),
            mock(SystemSettingsService.class), mock(GigCoinLedgerService.class),
            mock(com.wegotcha.backend.service.LowBalanceNotifier.class), mock(com.wegotcha.backend.service.JobCompletionService.class), mock(org.springframework.context.ApplicationEventPublisher.class), mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.OpenFees.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.GigHappenedService.class));

        c.complete(9L, null);
        job.setStatus(JobStatus.COMPLETED);
        c.complete(9L, null);

        verify(chat, org.mockito.Mockito.times(1)).postGigCompletedNotice(hired, poster);
    }

    @Test
    void postingAndBookingNeedAMobileNumber() {
        JobPostRepository jobs = mock(JobPostRepository.class);
        JobController c = rulesController(User.builder().id(22L).build(), jobs);
        for (org.junit.jupiter.api.function.Executable call : List.<org.junit.jupiter.api.function.Executable>of(
                () -> c.create(gigRequest(null, null)), () -> c.createFromService(new CreateServiceGigRequest()), () -> c.createFromGigster(booking(5L)))) {
            ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
            assertEquals(400, e.getStatusCode().value());
            assertEquals("Add your mobile number first. If you do not see where, update your app.", e.getReason());
        }
        verify(jobs, never()).save(any());
    }

    @Test
    void cancellingAfterTheArrivalNeedsAReason() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        job.setArrivedAt(com.wegotcha.backend.common.ManilaTime.now());
        var body = new com.wegotcha.backend.dto.CancelStayRequest();
        body.setReason("  ");
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> stateController(job, poster).cancel(9L, body)).getStatusCode().value());
        assertEquals(JobStatus.IN_PROGRESS, job.getStatus());
        body.setReason("Wrong tools");
        stateController(job, poster).cancel(9L, body);
        assertEquals(JobStatus.CANCELLED, job.getStatus());
    }

    @Test
    void anAppFromBeforeTheReasonCanStillCancelAfterTheArrival() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.IN_PROGRESS);
        job.setArrivedAt(com.wegotcha.backend.common.ManilaTime.now());
        stateController(job, poster).cancel(9L, null);
        assertEquals(JobStatus.CANCELLED, job.getStatus());
    }

    @Test
    void anOldScreenCannotInviteToAFinishedGig() {
        User poster = User.builder().id(21L).phone("09170000021").build();
        JobPost job = gigWithStatus(poster, JobStatus.COMPLETED);
        assertConflict("This gig is no longer open", () -> stateController(job, poster).inviteGigster(9L, Map.of("id", 31L)));
    }

    @Test
    void gigstersComeInPagesAndOnlyTheFirstWithoutALogin() {
        UserRepository users = mock(UserRepository.class);
        when(users.findNearbyByBarangayAndCity(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(
            java.util.stream.LongStream.rangeClosed(1, 60).mapToObj(i -> User.builder().id(100 + i).build()).toList());
        CurrentUser visitor = mock(CurrentUser.class), member = mock(CurrentUser.class);
        when(member.getOrNull()).thenReturn(User.builder().id(21L).phone("09170000021").build());
        SearchNearbyGigstersRequest req = new SearchNearbyGigstersRequest();
        req.setAnyLocation(true);
        assertEquals(50, gigsters(users, visitor, req));
        assertEquals(50, gigsters(users, member, req));
        req.setPage(1);
        assertEquals(0, gigsters(users, visitor, req));
        assertEquals(10, gigsters(users, member, req));
    }

    private int gigsters(UserRepository users, CurrentUser who, SearchNearbyGigstersRequest req) {
        return controllerWith(mock(JobPostRepository.class), mock(ApplicationRepository.class), users, who,
            mock(SystemSettingsService.class)).searchNearbyGigsters(req).getGigsters().size();
    }
}
