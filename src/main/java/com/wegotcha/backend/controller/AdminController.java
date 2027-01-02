package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.GigsterServiceMapper;
import com.wegotcha.backend.mapper.UserMapper;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.validation.Valid;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {
    private static final ZoneId ADMIN_DATE_ZONE = ManilaTime.ZONE_ID;

    private final UserRepository userRepo;
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final ReportRepository reportRepo;
    private final AppealRepository appealRepo;
    private final com.wegotcha.backend.service.ChatNotificationService chatNotificationService;
    private final MerchantRepository merchantRepo;
    private final MerchantProductRepository merchantProductRepo;
    private final ServiceProviderRepository serviceProviderRepo;
    private final ServicePackageRepository servicePackageRepo;
    private final com.wegotcha.backend.service.SystemSettingsService systemSettingsService;
    private final com.wegotcha.backend.service.GigCoinLedgerService gigCoinLedgerService;
    private final com.wegotcha.backend.service.StrikeService strikes;
    private final com.wegotcha.backend.service.AdminAuditService adminAuditService;
    private final com.wegotcha.backend.common.CurrentUser currentUser;
    private final GigsterServiceRepository gigsterServiceRepository;
    private final PropertyRepository propertyRepo;
    private final StayBookingRepository stayBookingRepo;
    private final GigCoinTransactionRepository gigCoinTransactionRepo;
    private final com.wegotcha.backend.service.NotificationService notifications;
    private final com.wegotcha.backend.repository.PartnerRiderRepository partnerRiderRepo;
    private final IdCheckRepository idCheckRepo;
    private final com.wegotcha.backend.repository.PhoneCodeRepository phoneCodeRepo;
    private final GigcoinTopupRequestRepository topupRepo;
    private final com.wegotcha.backend.repository.MerchantOrderRepository orderRepo;
    private final com.wegotcha.backend.repository.NotificationRepository notificationRepo;
    private final com.wegotcha.backend.repository.CrashReportRepository crashReportRepo;
    private final com.wegotcha.backend.repository.ChatPhotoRepository chatPhotoRepo;
    private final com.wegotcha.backend.service.SuspensionService suspensions;
    private final com.wegotcha.backend.service.GigHappenedService happenedService;

    @GetMapping("/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public SystemSettingsDTO getSettings() {
        return toSystemSettingsDTO(systemSettingsService.getOrCreate());
    }

    @PatchMapping("/settings")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public SystemSettingsDTO updateSettings(@Valid @RequestBody UpdateSystemSettingsRequest request) {
        com.wegotcha.backend.common.UploadUrl.requireUploadUrl(request.getGcashQrUrl(), false);
        com.wegotcha.backend.common.UploadUrl.requireUploadUrl(request.getDisplayQrUrl(), false);
        String[] gcash = new String[2]; // where top-ups are paid, before
        com.wegotcha.backend.domain.SystemSettings updated = systemSettingsService.update(settings -> {
            gcash[0] = settings.getGcashMobileNumber();
            gcash[1] = settings.getGcashQrUrl();
            if (request.getNewAccountFreeGigCoins() != null) settings.setNewAccountFreeGigCoins(request.getNewAccountFreeGigCoins());
            if (request.getGcashGigCoinsPerPhp() != null) settings.setGcashGigCoinsPerPhp(request.getGcashGigCoinsPerPhp());
            if (request.getStandardGigPostCost() != null) settings.setStandardGigPostCost(request.getStandardGigPostCost());
            if (request.getStandardScreeningUnlockCost() != null) settings.setStandardScreeningUnlockCost(request.getStandardScreeningUnlockCost());
            if (request.getMinGigRate() != null) settings.setMinGigRate(request.getMinGigRate());
            if (request.getMerchantsEnabled() != null) settings.setMerchantsEnabled(request.getMerchantsEnabled());
            if (request.getServicesEnabled() != null) settings.setServicesEnabled(request.getServicesEnabled());
            if (request.getPropertiesEnabled() != null) settings.setPropertiesEnabled(request.getPropertiesEnabled());
            if (request.getRiderBaseFee() != null) settings.setRiderBaseFee(request.getRiderBaseFee());
            if (request.getRiderBaseKm() != null) settings.setRiderBaseKm(request.getRiderBaseKm());
            if (request.getRiderFeePerTenthKm() != null) settings.setRiderFeePerTenthKm(request.getRiderFeePerTenthKm());
            if (request.getRiderMaxKm() != null) settings.setRiderMaxKm(request.getRiderMaxKm());
            if (request.getCodUnlockOrders() != null) settings.setCodUnlockOrders(request.getCodUnlockOrders());
            if (request.getCodMaxOrderTotal() != null) settings.setCodMaxOrderTotal(request.getCodMaxOrderTotal());
            if (request.getMerchantResponseMinutes() != null) settings.setMerchantResponseMinutes(request.getMerchantResponseMinutes());
            if (request.getPaymentWindowMinutes() != null) settings.setPaymentWindowMinutes(request.getPaymentWindowMinutes());
            if (request.getRiderSearchMinutes() != null) settings.setRiderSearchMinutes(request.getRiderSearchMinutes());
            if (request.getRiderDispatchRadiusKm() != null) settings.setRiderDispatchRadiusKm(request.getRiderDispatchRadiusKm());
            if (request.getRiderDispatchExclusiveMinutes() != null) settings.setRiderDispatchExclusiveMinutes(request.getRiderDispatchExclusiveMinutes());
            if (request.getRiderMaxActiveOrders() != null) settings.setRiderMaxActiveOrders(request.getRiderMaxActiveOrders());
            if (request.getRiderConfirmMinutes() != null) settings.setRiderConfirmMinutes(request.getRiderConfirmMinutes());
            if (request.getRiderStaleHours() != null) settings.setRiderStaleHours(request.getRiderStaleHours());
            if (request.getRidersEnabled() != null) settings.setRidersEnabled(request.getRidersEnabled());
            if (request.getRiderNearRequired() != null) settings.setRiderNearRequired(request.getRiderNearRequired());
            if (request.getGigsterFeePercent() != null) settings.setGigsterFeePercent(request.getGigsterFeePercent());
            if (request.getInviteInviterCoins() != null) settings.setInviteInviterCoins(request.getInviteInviterCoins());
            if (request.getInviteFriendCoins() != null) settings.setInviteFriendCoins(request.getInviteFriendCoins());
            if (request.getMaxWaitingOrders() != null) settings.setMaxWaitingOrders(request.getMaxWaitingOrders());
            if (request.getMaxWaitingStays() != null) settings.setMaxWaitingStays(request.getMaxWaitingStays());
            if (request.getMaxWaitingBookings() != null) settings.setMaxWaitingBookings(request.getMaxWaitingBookings());
            if (request.getMaxActiveGigs() != null) settings.setMaxActiveGigs(request.getMaxActiveGigs());
            if (request.getGigPhotosPerDay() != null) settings.setGigPhotosPerDay(request.getGigPhotosPerDay());
            if (request.getProfilePhotosPerDay() != null) settings.setProfilePhotosPerDay(request.getProfilePhotosPerDay());
            if (request.getReviewPhotosPerDay() != null) settings.setReviewPhotosPerDay(request.getReviewPhotosPerDay());
            if (request.getGcashQrUrl() != null) settings.setGcashQrUrl(request.getGcashQrUrl());
            if (request.getDisplayQrUrl() != null) settings.setDisplayQrUrl(request.getDisplayQrUrl());
            if (request.getGcashAccountName() != null) settings.setGcashAccountName(request.getGcashAccountName());
            if (request.getGcashMobileNumber() != null) settings.setGcashMobileNumber(request.getGcashMobileNumber());
            if (request.getCountFrom() != null) settings.setCountFrom(parseDay(request.getCountFrom()));
            return settings;
        });
        String change = (java.util.Objects.equals(gcash[0], updated.getGcashMobileNumber()) ? "" : "GCash number " + gcash[0] + " to " + updated.getGcashMobileNumber() + ". ")
            + (java.util.Objects.equals(gcash[1], updated.getGcashQrUrl()) ? "" : "GCash QR code changed.");
        adminAuditService.record("CHANGE_SETTINGS", "SETTINGS", null, change.isEmpty() ? null : change.trim());
        updated.setUpdatedBy(currentUser.get().getEmail());
        return toSystemSettingsDTO(updated);
    }

    @PatchMapping("/merchants/{id}/completion-deduction")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO updateMerchantCompletionDeduction(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCompletionDeductionRequest request) {
        Merchant merchant = merchantRepo.findById(id).orElseThrow();
        if (request.getCompletionGigCoinsDeduction() != null) merchant.setCompletionGigCoinsDeduction(request.getCompletionGigCoinsDeduction());
        if (request.getCompletionFeePercent() != null) merchant.setCompletionFeePercent(request.getCompletionFeePercent());
        merchant.setUpdatedAt(ManilaTime.now());
        return toAdminMerchantDto(merchantRepo.save(merchant), false);
    }

    @PatchMapping("/service-providers/{id}/completion-deduction")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO updateServiceProviderCompletionDeduction(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCompletionDeductionRequest request) {
        ServiceProvider provider = serviceProviderRepo.findById(id).orElseThrow();
        if (request.getCompletionGigCoinsDeduction() != null) provider.setCompletionGigCoinsDeduction(request.getCompletionGigCoinsDeduction());
        if (request.getCompletionFeePercent() != null) provider.setCompletionFeePercent(request.getCompletionFeePercent());
        provider.setUpdatedAt(ManilaTime.now());
        adminAuditService.record("SET_PROVIDER_DEDUCTION", "SERVICE_PROVIDER", id,
            "deduction=" + request.getCompletionGigCoinsDeduction() + " percent=" + request.getCompletionFeePercent());
        return toAdminServiceProviderDto(serviceProviderRepo.save(provider), false);
    }

    @PatchMapping("/merchants/{id}/gig-post-cost")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO updateMerchantGigPostCost(
            @PathVariable Long id,
            @Valid @RequestBody UpdateGigPostCostRequest request) {
        Merchant merchant = merchantRepo.findById(id).orElseThrow();
        merchant.setGigPostCost(request.getGigPostCost());
        merchant.setUpdatedAt(ManilaTime.now());
        return toAdminMerchantDto(merchantRepo.save(merchant), false);
    }

    @PatchMapping("/merchants/{id}/screening-unlock-cost")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO updateMerchantScreeningUnlockCost(
            @PathVariable Long id,
            @Valid @RequestBody UpdateScreeningUnlockCostRequest request) {
        Merchant merchant = merchantRepo.findById(id).orElseThrow();
        merchant.setScreeningUnlockCost(request.getScreeningUnlockCost());
        merchant.setUpdatedAt(ManilaTime.now());
        return toAdminMerchantDto(merchantRepo.save(merchant), false);
    }

    @PatchMapping("/service-providers/{id}/gig-post-cost")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO updateServiceProviderGigPostCost(
            @PathVariable Long id,
            @Valid @RequestBody UpdateGigPostCostRequest request) {
        ServiceProvider provider = serviceProviderRepo.findById(id).orElseThrow();
        provider.setGigPostCost(request.getGigPostCost());
        provider.setUpdatedAt(ManilaTime.now());
        return toAdminServiceProviderDto(serviceProviderRepo.save(provider), false);
    }

    // ---------- Overview ----------

    @GetMapping("/overview")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminOverviewDTO overview() {
        Map<ApplicationStatus, Long> appsByStatus = new EnumMap<>(ApplicationStatus.class);
        for (Object[] row : applicationRepo.countGroupedByStatus()) {
            appsByStatus.put((ApplicationStatus) row[0], ((Number) row[1]).longValue());
        }

        Double completedValue = jobRepo.sumCompletedGigValue();

        Map<StayStatus, Long> staysByStatus = new EnumMap<>(StayStatus.class);
        for (Object[] row : stayBookingRepo.countGroupedByStatus()) {
            staysByStatus.put((StayStatus) row[0], ((Number) row[1]).longValue());
        }
        Long stayGigCoins = gigCoinTransactionRepo.sumChargedByType(TransactionType.COMPLETION_DEDUCTION_STAY);

        return AdminOverviewDTO.builder()
            .totalUsers(userRepo.count())
            .activeUsers(userRepo.countByEnabledTrue())
            .suspendedUsers(userRepo.countByEnabledFalse())
            .totalClients(jobRepo.countDistinctClients())
            .totalGigsters(applicationRepo.countDistinctGigsters())
            .totalGigs(jobRepo.count())
            .openGigs(jobRepo.countByStatus(JobStatus.OPEN))
            .inProgressGigs(jobRepo.countByStatus(JobStatus.IN_PROGRESS))
            .completedGigs(jobRepo.countByStatus(JobStatus.COMPLETED))
            .cancelledGigs(jobRepo.countByStatus(JobStatus.CANCELLED))
            .merchantGigs(jobRepo.countBySourceType(GigSourceType.MERCHANT))
            .serviceGigs(jobRepo.countBySourceType(GigSourceType.SERVICE))
            .totalMerchants(merchantRepo.count())
            .activeMerchants(merchantRepo.countByIsActiveTrue())
            .openMerchants(merchantRepo.countByIsOpenTrue())
            .pendingMerchants(merchantRepo.countByIsVerifiedFalseAndIsActiveTrue())
            .totalServiceProviders(serviceProviderRepo.count())
            .activeServiceProviders(serviceProviderRepo.countByIsActiveTrue())
            .verifiedServiceProviders(serviceProviderRepo.countByIsVerifiedTrue())
            .pendingServiceProviders(serviceProviderRepo.countByIsVerifiedFalseAndIsActiveTrue())
            .urgentGigsToday(jobRepo.countUrgentOpenSince(ManilaTime.today().atStartOfDay()))
            .totalProperties(propertyRepo.count())
            .activeProperties(propertyRepo.countByIsActiveTrue())
            .pendingProperties(propertyRepo.countByIsVerifiedFalseAndIsActiveTrue())
            .staysByStatus(staysByStatus)
            .stayGigCoinsEarned(stayGigCoins != null ? stayGigCoins : 0L)
            .totalApplications(applicationRepo.count())
            .applicationsByStatus(appsByStatus)
            .totalGigCoinsInCirculation(userRepo.sumGigCoins() != null ? userRepo.sumGigCoins() : 0L)
            .totalCompletedGigValuePhp(completedValue != null ? completedValue : 0.0)
            .openReportsCount(reportRepo.countByStatus(ReportStatus.PENDING))
            .pendingAppealsCount(appealRepo.countByStatus(AppealStatus.PENDING))
            .pendingDisputes(reportRepo.countWaitingDisputes())
            .pendingComplaints(reportRepo.countWaitingComplaints())
            .ordersToCheck(orderRepo.countToCheck())
            .staysToCheck(stayBookingRepo.countByFlaggedAtIsNotNull())
            .gigsToCheck(jobRepo.countByFlaggedAtIsNotNull())
            .pendingPhoneChecks(phoneCodeRepo.countToSend())
            .crashReports(crashReportRepo.count())
            .openHelpRequests(notificationRepo.countOpenHelpRequests())
            .pendingTopups(topupRepo.countByStatus(TopupStatus.PENDING))
            .pendingRiders(partnerRiderRepo.countByStatus(PartnerRiderStatus.PENDING_ADMIN))
            .pendingIdChecks(idCheckRepo.countByStatus(IdCheckStatus.PENDING))
            .topBarangays(buildTopBarangays())
            .build();
    }

    @GetMapping("/merchants")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminCatalogPartnerDTO> merchants(@RequestParam(required = false) String q,
                                                   @RequestParam(required = false) Boolean verified,
                                                   @RequestParam(required = false) Boolean active,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by(Sort.Order.desc("createdAt")));
        return merchantRepo.adminSearch(q == null ? "" : q.trim(), verified, active, pageable)
            .map(merchant -> toAdminMerchantDto(merchant, false));
    }

    @GetMapping("/merchants/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminCatalogPartnerDTO merchant(@PathVariable Long id) {
        Merchant merchant = merchantRepo.findWithProductsById(id).orElseThrow();
        return toAdminMerchantDto(merchant, true);
    }

    @PatchMapping("/merchants/{id}/moderation")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO moderateMerchant(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCatalogPartnerModerationRequest request) {
        Merchant merchant = merchantRepo.findById(id).orElseThrow();
        if (!Boolean.TRUE.equals(merchant.getIsVerified()) && Boolean.TRUE.equals(request.getIsVerified())) {
            notifications.notify(merchant.getOwner(), null, com.wegotcha.backend.domain.NotificationType.ACCOUNT,
                "Store verified", "Your store \"" + merchant.getName() + "\" was verified by an admin.",
                "/merchant-dashboard", "verified-merchant:" + id);
        }
        if (merchant.getClosedAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "The owner closed this store");
        merchant.setIsVerified(request.getIsVerified());
        merchant.setIsActive(request.getIsActive());
        merchant.setUpdatedAt(ManilaTime.now());
        adminAuditService.record("MODERATE_MERCHANT", "MERCHANT", id,
            "verified=" + request.getIsVerified() + " active=" + request.getIsActive());
        if (!Boolean.TRUE.equals(request.getIsVerified()) || !Boolean.TRUE.equals(request.getIsActive())) suspensions.stopStore(id);
        return toAdminMerchantDto(merchantRepo.save(merchant), false);
    }

    @GetMapping("/service-providers")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminCatalogPartnerDTO> serviceProviders(@RequestParam(required = false) String q,
                                                          @RequestParam(required = false) Boolean verified,
                                                          @RequestParam(required = false) Boolean active,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by(Sort.Order.desc("createdAt")));
        return serviceProviderRepo.adminSearch(q == null ? "" : q.trim(), verified, active, pageable)
            .map(provider -> toAdminServiceProviderDto(provider, false));
    }

    @GetMapping("/service-providers/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminCatalogPartnerDTO serviceProvider(@PathVariable Long id) {
        ServiceProvider provider = serviceProviderRepo.findWithPackagesById(id).orElseThrow();
        return toAdminServiceProviderDto(provider, true);
    }

    @PatchMapping("/service-providers/{id}/moderation")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminCatalogPartnerDTO moderateServiceProvider(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCatalogPartnerModerationRequest request) {
        ServiceProvider provider = serviceProviderRepo.findById(id).orElseThrow();
        if (!Boolean.TRUE.equals(provider.getIsVerified()) && Boolean.TRUE.equals(request.getIsVerified())) {
            notifications.notify(provider.getOwner(), null, com.wegotcha.backend.domain.NotificationType.ACCOUNT,
                "Service verified", "Your service profile \"" + provider.getName() + "\" was verified by an admin.",
                "/service-dashboard", "verified-service-provider:" + id);
        }
        if (provider.getClosedAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "The owner closed this service");
        provider.setIsVerified(request.getIsVerified());
        provider.setIsActive(request.getIsActive());
        provider.setUpdatedAt(ManilaTime.now());
        adminAuditService.record("MODERATE_SERVICE_PROVIDER", "SERVICE_PROVIDER", id,
            "verified=" + request.getIsVerified() + " active=" + request.getIsActive());
        if (!Boolean.TRUE.equals(request.getIsVerified()) || !Boolean.TRUE.equals(request.getIsActive())) suspensions.stopService(id);
        return toAdminServiceProviderDto(serviceProviderRepo.save(provider), false);
    }

    private SystemSettingsDTO toSystemSettingsDTO(com.wegotcha.backend.domain.SystemSettings settings) {
        return SystemSettingsDTO.builder()
            .newAccountFreeGigCoins(settings.getNewAccountFreeGigCoins())
            .gcashGigCoinsPerPhp(settings.getGcashGigCoinsPerPhp())
            .standardGigPostCost(settings.getStandardGigPostCost())
            .standardScreeningUnlockCost(settings.getStandardScreeningUnlockCost())
            .minGigRate(settings.getMinGigRate())
            .merchantsEnabled(Boolean.TRUE.equals(settings.getMerchantsEnabled()))
            .servicesEnabled(Boolean.TRUE.equals(settings.getServicesEnabled()))
            .propertiesEnabled(Boolean.TRUE.equals(settings.getPropertiesEnabled()))
            .riderBaseFee(settings.getRiderBaseFee())
            .riderBaseKm(settings.getRiderBaseKm())
            .riderFeePerTenthKm(settings.getRiderFeePerTenthKm())
            .riderMaxKm(settings.getRiderMaxKm())
            .codUnlockOrders(settings.getCodUnlockOrders())
            .codMaxOrderTotal(settings.getCodMaxOrderTotal())
            .merchantResponseMinutes(settings.getMerchantResponseMinutes())
            .paymentWindowMinutes(settings.getPaymentWindowMinutes())
            .riderSearchMinutes(settings.getRiderSearchMinutes())
            .riderDispatchRadiusKm(settings.getRiderDispatchRadiusKm())
            .riderDispatchExclusiveMinutes(settings.getRiderDispatchExclusiveMinutes())
            .riderMaxActiveOrders(settings.getRiderMaxActiveOrders())
            .riderConfirmMinutes(settings.getRiderConfirmMinutes())
            .riderStaleHours(settings.getRiderStaleHours())
            .ridersEnabled(Boolean.TRUE.equals(settings.getRidersEnabled()))
            .riderNearRequired(Boolean.TRUE.equals(settings.getRiderNearRequired()))
            .gigsterFeePercent(com.wegotcha.backend.service.ServiceFee.percent(settings.getGigsterFeePercent()))
            .inviteInviterCoins(settings.getInviteInviterCoins())
            .inviteFriendCoins(settings.getInviteFriendCoins())
            .maxWaitingOrders(settings.getMaxWaitingOrders())
            .maxWaitingStays(settings.getMaxWaitingStays())
            .maxWaitingBookings(settings.getMaxWaitingBookings())
            .maxActiveGigs(settings.getMaxActiveGigs())
            .gigPhotosPerDay(settings.getGigPhotosPerDay())
            .profilePhotosPerDay(settings.getProfilePhotosPerDay())
            .reviewPhotosPerDay(settings.getReviewPhotosPerDay())
            .gcashQrUrl(settings.getGcashQrUrl())
            .displayQrUrl(settings.getDisplayQrUrl())
            .gcashAccountName(settings.getGcashAccountName())
            .gcashMobileNumber(settings.getGcashMobileNumber())
            .countFrom(settings.getCountFrom())
            .updatedAt(settings.getUpdatedAt())
            .updatedBy(settings.getUpdatedBy())
            .build();
    }

    private AdminCatalogPartnerDTO toAdminMerchantDto(Merchant merchant, boolean includeCatalogItems) {
        List<AdminCatalogItemDTO> items = includeCatalogItems
            ? merchant.getProducts().stream().map(product -> AdminCatalogItemDTO.builder()
                .id(product.getId())
                .name(product.getName())
                .description(product.getDescription())
                .image(product.getImage())
                .price(product.getPrice())
                .available(product.getInStock())
                .build()).toList()
            : List.of();
        User owner = merchant.getOwner();
        return AdminCatalogPartnerDTO.builder()
            .id(merchant.getId())
            .ownerId(owner.getId())
            .ownerName(fullName(owner))
            .ownerEmail(owner.getEmail())
            .name(merchant.getName())
            .categories(merchant.getCategories() == null
                ? List.of()
                : merchant.getCategories().stream().sorted().map(Enum::name).toList())
            .barangay(merchant.getBarangay())
            .city(merchant.getCity())
            .isVerified(merchant.getIsVerified())
            .isActive(merchant.getIsActive())
            .isAvailable(merchant.getIsOpen())
            .catalogItemCount(includeCatalogItems ? (long) items.size() : merchantProductRepo.countByMerchantId(merchant.getId()))
            .createdAt(merchant.getCreatedAt())
            .catalogItems(items)
            .completionGigCoinsDeduction(merchant.getCompletionGigCoinsDeduction())
            .completionFeePercent(merchant.getCompletionFeePercent())
            .gigCoinsBalance(owner.getGigCoins() != null ? owner.getGigCoins() : 0)
            .gigPostCost(merchant.getGigPostCost())
            .screeningUnlockCost(merchant.getScreeningUnlockCost())
            .build();
    }

    private AdminCatalogPartnerDTO toAdminServiceProviderDto(ServiceProvider provider, boolean includeCatalogItems) {
        List<AdminCatalogItemDTO> items = includeCatalogItems
            ? provider.getPackages().stream().map(item -> AdminCatalogItemDTO.builder()
                .id(item.getId())
                .name(item.getName())
                .description(item.getDescription())
                .image(item.getImage())
                .price(item.getRate())
                .available(item.getIsActive())
                .estimatedDuration(item.getEstimatedDuration())
                .build()).toList()
            : List.of();
        User owner = provider.getOwner();
        return AdminCatalogPartnerDTO.builder()
            .id(provider.getId())
            .ownerId(owner.getId())
            .ownerName(fullName(owner))
            .ownerEmail(owner.getEmail())
            .name(provider.getName())
            .categories(List.of(provider.getCategory().name()))
            .barangay(provider.getBarangay())
            .city(provider.getCity())
            .isVerified(provider.getIsVerified())
            .isActive(provider.getIsActive())
            .isAvailable(provider.getIsAvailable())
            .catalogItemCount(includeCatalogItems ? (long) items.size() : servicePackageRepo.countByProviderId(provider.getId()))
            .createdAt(provider.getCreatedAt())
            .catalogItems(items)
            .completionGigCoinsDeduction(provider.getCompletionGigCoinsDeduction())
            .completionFeePercent(provider.getCompletionFeePercent())
            .gigCoinsBalance(owner.getGigCoins() != null ? owner.getGigCoins() : 0)
            .gigPostCost(provider.getGigPostCost())
            .build();
    }

    private List<BarangayStatsDTO> buildTopBarangays() {
        Map<String, BarangayStatsDTO> byKey = new LinkedHashMap<>();

        for (Object[] row : userRepo.topBarangayUserCounts()) {
            BarangayStatsDTO d = byKey.computeIfAbsent(key((String) row[0], (String) row[1]),
                k -> newBarangay((String) row[0], (String) row[1]));
            d.setUserCount(d.getUserCount() + ((Number) row[2]).longValue());
        }
        for (Object[] row : jobRepo.topBarangayGigCounts()) {
            BarangayStatsDTO d = byKey.computeIfAbsent(key((String) row[0], (String) row[1]),
                k -> newBarangay((String) row[0], (String) row[1]));
            d.setGigCount(d.getGigCount() + ((Number) row[2]).longValue());
        }
        for (Object[] row : jobRepo.topBarangayCompletedCounts()) {
            BarangayStatsDTO d = byKey.computeIfAbsent(key((String) row[0], (String) row[1]),
                k -> newBarangay((String) row[0], (String) row[1]));
            d.setCompletedGigCount(d.getCompletedGigCount() + ((Number) row[2]).longValue());
        }

        return byKey.values().stream()
            .sorted(Comparator
                .comparing(BarangayStatsDTO::getUserCount, Comparator.nullsFirst(Comparator.reverseOrder()))
                .thenComparing(BarangayStatsDTO::getGigCount, Comparator.nullsFirst(Comparator.reverseOrder())))
            .limit(10)
            .collect(Collectors.toList());
    }

    private static BarangayStatsDTO newBarangay(String barangay, String city) {
        return BarangayStatsDTO.builder()
            .barangay(barangay).city(city)
            .userCount(0L).gigCount(0L).completedGigCount(0L)
            .build();
    }

    /** With the province: towns in different provinces share names. */
    static String key(String barangay, String city) {
        String b = barangay != null ? barangay.trim().toLowerCase() : "";
        String c = city != null ? city.trim().toLowerCase() : "";
        return b + "|" + c;
    }

    // ---------- Gigs ----------

    @GetMapping("/applications")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminApplicationDTO> applications(@RequestParam(required = false) String status,
                                                   @RequestParam(required = false) String q,
                                                   @RequestParam(required = false) String startDate,
                                                   @RequestParam(required = false) String endDate,
                                                   @RequestParam(required = false) Integer timeStartSeconds,
                                                   @RequestParam(required = false) Integer timeEndSeconds,
                                                   @RequestParam(defaultValue = "false") boolean timeEndInclusive,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        ApplicationStatus applicationStatus = parseApplicationStatus(status);
        String keyword = blankToEmpty(q);
        LocalDateTime start = parseDate(startDate);
        LocalDateTime end = parseDate(endDate);
        validateDateRange(start, end);
        validateTimeRange(timeStartSeconds, timeEndSeconds);
        PageRequest pageable = PageRequest.of(
            page,
            size,
            Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<Application> applications = applicationRepo.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (applicationStatus != null) {
                predicates.add(cb.equal(root.get("status"), applicationStatus));
            }
            if (start != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), start));
            }
            if (end != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), end));
            }
            addTimeRangePredicates(
                predicates,
                cb,
                root.<LocalDateTime>get("createdAt"),
                timeStartSeconds,
                timeEndSeconds,
                timeEndInclusive
            );
            if (!keyword.isBlank()) {
                Join<Application, JobPost> job = root.join("job", JoinType.LEFT);
                Join<Application, User> applicant = root.join("applicant", JoinType.LEFT);
                Join<JobPost, User> poster = job.join("poster", JoinType.LEFT);
                String pattern = "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
                predicates.add(cb.or(
                    cb.like(cb.lower(job.<String>get("title")), pattern, '\\'),
                    cb.like(cb.lower(applicant.<String>get("firstName")), pattern, '\\'),
                    cb.like(cb.lower(applicant.<String>get("lastName")), pattern, '\\'),
                    cb.like(cb.lower(cb.concat(
                        cb.concat(
                            cb.coalesce(applicant.<String>get("firstName"), ""),
                            " "),
                        cb.coalesce(applicant.<String>get("lastName"), ""))), pattern, '\\'),
                    cb.like(cb.lower(applicant.<String>get("email")), pattern, '\\'),
                    cb.like(cb.lower(poster.<String>get("firstName")), pattern, '\\'),
                    cb.like(cb.lower(poster.<String>get("lastName")), pattern, '\\'),
                    cb.like(cb.lower(cb.concat(
                        cb.concat(
                            cb.coalesce(poster.<String>get("firstName"), ""),
                            " "),
                        cb.coalesce(poster.<String>get("lastName"), ""))), pattern, '\\'),
                    cb.like(cb.lower(poster.<String>get("email")), pattern, '\\'),
                    cb.like(cb.lower(job.<String>get("barangay")), pattern, '\\'),
                    cb.like(cb.lower(job.<String>get("city")), pattern, '\\')
                ));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);
        return applications.map(this::toAdminApplicationDto);
    }

    @GetMapping("/gigs")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminGigDTO> gigs(@RequestParam(required = false) JobStatus status,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) String barangay,
                                  @RequestParam(required = false) String city,
                                  @RequestParam(defaultValue = "false") boolean check,
                                  @RequestParam(defaultValue = "false") boolean urgentToday,
                                  @RequestParam(defaultValue = "false") boolean scheduled,
                                  @RequestParam(defaultValue = "false") boolean flexible,
                                  @RequestParam(required = false) String startDate,
                                  @RequestParam(required = false) String endDate,
                                  @RequestParam(required = false) Integer timeStartSeconds,
                                  @RequestParam(required = false) Integer timeEndSeconds,
                                  @RequestParam(defaultValue = "false") boolean timeEndInclusive,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        LocalDateTime start = parseDate(startDate);
        LocalDateTime end = parseDate(endDate);
        validateDateRange(start, end);
        validateTimeRange(timeStartSeconds, timeEndSeconds);
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt")));
        if (check) return jobRepo.findByFlaggedAtIsNotNull(PageRequest.of(page, size, Sort.by("flaggedAt"))).map(this::toAdminGigDto);
        return jobRepo.searchAllForAdmin(
                status != null,
                status != null ? status : JobStatus.OPEN,
                blankToEmpty(q),
                blankToEmpty(barangay),
                blankToEmpty(city),
                urgentToday,
                scheduled,
                flexible,
                ManilaTime.today().atStartOfDay(),
                start != null,
                start != null ? start : ManilaTime.now(),
                end != null,
                end != null ? end : ManilaTime.now(),
                timeStartSeconds != null,
                timeKey(timeStartSeconds),
                timeEndSeconds != null,
                timeKey(timeEndSeconds),
                timeEndInclusive,
                pageable)
            .map(this::toAdminGigDto);
    }

    @GetMapping("/gigs/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public AdminGigDTO gig(@PathVariable Long id) {
        JobPost job = jobRepo.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Gig not found"));
        return toAdminGigDetailDto(job);
    }

    /** The admin's answer on a marked gig: COMPLETE takes the fee, CONTINUE takes the mark away. Cancelling has its own endpoint. */
    @PostMapping("/gigs/{id}/settle")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminGigDTO settleGig(@PathVariable Long id, @RequestParam GigAnswer answer, @RequestParam(required = false) Double hours) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        happenedService.settle(j, answer == GigAnswer.COMPLETE, hours);
        adminAuditService.record("SETTLE_GIG", "GIG", id, answer.name() + (hours == null ? "" : " hours=" + hours));
        return toAdminGigDetailDto(j);
    }

    public enum GigAnswer { COMPLETE, CONTINUE }

    @PatchMapping("/gigs/{id}/cancel")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminGigDTO cancelGig(@PathVariable Long id) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        if (j.getStatus() != JobStatus.OPEN && j.getStatus() != JobStatus.IN_PROGRESS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This gig is already " + (j.getStatus() == JobStatus.COMPLETED ? "completed" : "cancelled"));
        }
        int refund = com.wegotcha.backend.service.ServiceFee.postRefund(j, () -> applicationRepo.existsByJobId(id), systemSettingsService);
        if (refund > 0) {
            gigCoinLedgerService.creditUser(j.getPoster(), refund, TransactionType.GIG_CANCEL_REFUND,
                "Gig cancellation refund for gig #" + id, j, currentUser.get().getEmail());
        }
        boolean marked = j.getFlaggedAt() != null;
        j.setFlaggedAt(null);
        j.setStatus(JobStatus.CANCELLED);
        j.setUpdatedAt(ManilaTime.now());
        jobRepo.save(j);
        adminAuditService.record("CANCEL_GIG", "GIG", id, j.getTitle());
        applicationRepo.findByJobId(id).forEach(a -> chatNotificationService.postGigCancelledNotice(a, ""));
        if (marked) chatNotificationService.postAdminCancelledGig(j, "Admin checked it.");
        return toAdminGigDetailDto(j);
    }

    // ---------- Users ----------

    @GetMapping("/users")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminUserDTO> users(@RequestParam(required = false) String q,
                                    @RequestParam(required = false) Role role,
                                    @RequestParam(required = false) Boolean enabled,
                                    @RequestParam(defaultValue = "ALL") String activity,
                                    @RequestParam(name = "hasGigCoins", defaultValue = "false") boolean hasGigCoins,
                                    @RequestParam(name = "zeroGigCoins", defaultValue = "false") boolean zeroGigCoins,
                                    @RequestParam(required = false) String startDate,
                                    @RequestParam(required = false) String endDate,
                                    @RequestParam(required = false) Integer timeStartSeconds,
                                    @RequestParam(required = false) Integer timeEndSeconds,
                                    @RequestParam(defaultValue = "false") boolean timeEndInclusive,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        LocalDateTime start = parseDate(startDate);
        LocalDateTime end = parseDate(endDate);
        validateDateRange(start, end);
        validateTimeRange(timeStartSeconds, timeEndSeconds);
        Sort sort = hasGigCoins
            ? Sort.by(Sort.Order.desc("gigCoins"), Sort.Order.desc("createdAt"))
            : Sort.by(Sort.Order.desc("createdAt"));
        PageRequest pageable = PageRequest.of(page, size, sort);
        return userRepo.searchAllForAdmin(
                blankToEmpty(q),
                role != null,
                role != null ? role : Role.USER,
                enabled != null,
                enabled != null ? enabled : Boolean.TRUE,
                activity,
                hasGigCoins,
                zeroGigCoins,
                start != null,
                start != null ? start : ManilaTime.now(),
                end != null,
                end != null ? end : ManilaTime.now(),
                timeStartSeconds != null,
                timeKey(timeStartSeconds),
                timeEndSeconds != null,
                timeKey(timeEndSeconds),
                timeEndInclusive,
                pageable)
            .map(this::toAdminUserDto);
    }

    @GetMapping("/users/{id}/gigster-services")
    @PreAuthorize("hasRole('ADMIN')")
    public List<GigsterServiceDTO> userGigsterServices(@PathVariable Long id) {
        userRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return gigsterServiceRepository.findByOwnerIdOrderBySortOrderAscIdAsc(id)
            .stream().map(GigsterServiceMapper::toDto).toList();
    }

    @PatchMapping("/users/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminUserDTO setUserStatus(@PathVariable Long id, @RequestBody UpdateUserStatusRequest req) {
        User u = userRepo.findById(id).orElseThrow();
        boolean enabled = req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE;
        boolean suspend = !enabled && !Boolean.FALSE.equals(u.getEnabled());
        if (suspend) {
            // Invalidate every token already issued before the suspension.
            u.setTokenVersion((u.getTokenVersion() == null ? 0 : u.getTokenVersion()) + 1);
        }
        u.setEnabled(enabled);
        adminAuditService.record(enabled ? "ACTIVATE_USER" : "SUSPEND_USER", "USER", id, null);
        u.setUpdatedAt(ManilaTime.now());
        userRepo.save(u);
        if (suspend) suspensions.stopWork(u);
        return toAdminUserDto(u);
    }

    /** What suspending this person would cancel, and what would stay open for an admin. */
    @GetMapping("/users/{id}/open-work")
    @PreAuthorize("hasRole('ADMIN')")
    public List<OpenWorkDTO> openWork(@PathVariable Long id) { return suspensions.openWork(id); }

    @PostMapping("/users/{id}/gigcoins")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminUserDTO adjustGigCoins(@PathVariable Long id, @RequestBody AdjustGigCoinsRequest req) {
        int amount = req.getAmount() != null ? req.getAmount() : 0;
        if (amount > 100_000 || amount < -100_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Change at most 100,000 GigCoins at a time");
        User u = userRepo.findByIdForUpdate(id).orElseThrow();
        if (amount == 0) return toAdminUserDto(u);
        String note = "Admin adjustment"
            + (req.getReason() != null && !req.getReason().isBlank() ? ": " + req.getReason().trim() : "");
        String actor = currentUser.get().getEmail();
        try {
            if (amount > 0) {
                gigCoinLedgerService.creditUser(u, amount, TransactionType.ADMIN_ADJUSTMENT, note, null, actor);
            } else {
                gigCoinLedgerService.debitUser(u, -amount, TransactionType.ADMIN_ADJUSTMENT, note, null, actor);
            }
        } catch (com.wegotcha.backend.exception.InsufficientGigCoinsException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "User only has " + e.getCurrentBalance() + " GigCoin(s); cannot deduct " + (-amount) + ".");
        }
        adminAuditService.record("ADJUST_GIGCOINS", "USER", id, note + " (" + amount + ")");
        u.setUpdatedAt(ManilaTime.now());
        return toAdminUserDto(u);
    }

    // ---------- Reports ----------

    @GetMapping("/reports")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<AdminReportDTO> reports(@RequestParam(required = false) ReportStatus status,
                                        @RequestParam(required = false) String scope,
                                        @RequestParam(required = false) String startDate,
                                        @RequestParam(required = false) String endDate,
                                        @RequestParam(required = false) String q,
                                        @RequestParam(required = false) Integer timeStartSeconds,
                                        @RequestParam(required = false) Integer timeEndSeconds,
                                        @RequestParam(defaultValue = "false") boolean timeEndInclusive,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("reportedAt")));
        LocalDateTime start = parseDate(startDate);
        LocalDateTime end = parseDate(endDate);
        validateDateRange(start, end);
        validateTimeRange(timeStartSeconds, timeEndSeconds);
        String search = normalizeReportSearch(q);
        Page<Report> reports = reportRepo.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            // scope=TARGET is the Reports tab: user and listing reports only. Every other caller (the Disputes
            // tab and its exports) gets gig and chat reports only, since those have refund actions.
            if ("TARGET".equalsIgnoreCase(scope)) {
                predicates.add(root.get("type").in(ReportType.USER_REPORT, ReportType.LISTING_REPORT));
            } else {
                // Old rows can have a null type (read as GIG_REPORT), and NOT IN alone would drop them.
                predicates.add(cb.or(cb.isNull(root.get("type")),
                    cb.not(root.get("type").in(ReportType.USER_REPORT, ReportType.LISTING_REPORT))));
            }
            if (start != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("reportedAt"), start));
            }
            if (end != null) {
                predicates.add(cb.lessThan(root.get("reportedAt"), end));
            }
            addTimeRangePredicates(
                predicates,
                cb,
                root.<LocalDateTime>get("reportedAt"),
                timeStartSeconds,
                timeEndSeconds,
                timeEndInclusive
            );
            if (!search.isEmpty()) {
                predicates.add(adminReportSearchPredicate(root, query, cb, search));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);
        return reports.map(r -> toAdminReportDto(r, false));
    }

    private Predicate adminReportSearchPredicate(Root<Report> root, CriteriaQuery<?> query,
                                                CriteriaBuilder cb, String search) {
        Join<Report, User> reporter = root.join("reporter", JoinType.LEFT);
        Join<Report, User> target = root.join("targetUser", JoinType.LEFT);
        Join<Report, JobPost> job = root.join("job", JoinType.LEFT);
        Join<JobPost, User> client = job.join("poster", JoinType.LEFT);
        Join<Report, Application> application = root.join("application", JoinType.LEFT);
        Join<Application, User> gigster = application.join("applicant", JoinType.LEFT);
        String pattern = "%" + escapeLike(search) + "%";

        List<Predicate> matches = new ArrayList<>();
        matches.add(containsText(cb, root.<String>get("reason"), pattern));
        matches.add(containsText(cb, root.<String>get("note"), pattern));
        matches.add(containsText(cb, root.<String>get("adminNote"), pattern));
        matches.add(containsText(cb, root.<String>get("chatSnapshot"), pattern));
        matches.add(containsText(cb, root.get("type").as(String.class), pattern));
        matches.add(containsText(cb, job.<String>get("title"), pattern));
        matches.add(containsText(cb, job.<String>get("barangay"), pattern));
        matches.add(containsText(cb, job.<String>get("city"), pattern));
        matches.add(containsText(cb, cb.concat(
            cb.concat(cb.coalesce(job.<String>get("barangay"), ""), ", "),
            cb.coalesce(job.<String>get("city"), "")
        ), pattern));
        matches.add(containsText(cb, root.get("status").as(String.class), pattern));

        addUserTextMatches(matches, cb, reporter, pattern);
        addUserTextMatches(matches, cb, target, pattern);
        addUserTextMatches(matches, cb, client, pattern);
        addUserTextMatches(matches, cb, gigster, pattern);

        Subquery<Long> appealMatch = query.subquery(Long.class);
        Root<Appeal> appeal = appealMatch.from(Appeal.class);
        Join<Appeal, User> appellant = appeal.join("appellant", JoinType.LEFT);
        List<Predicate> appealMatches = new ArrayList<>();
        appealMatches.add(containsText(cb, appeal.<String>get("reason"), pattern));
        addUserTextMatches(appealMatches, cb, appellant, pattern);
        appealMatch.select(appeal.<Long>get("id")).where(cb.and(
            cb.equal(appeal.get("report").get("id"), root.get("id")),
            cb.or(appealMatches.toArray(new Predicate[0]))
        ));
        matches.add(cb.exists(appealMatch));

        Subquery<Long> assignedGigsterMatch = query.subquery(Long.class);
        Root<Application> acceptedApplication = assignedGigsterMatch.from(Application.class);
        Join<Application, User> assignedGigster = acceptedApplication.join("applicant", JoinType.LEFT);
        List<Predicate> assignedMatches = new ArrayList<>();
        addUserTextMatches(assignedMatches, cb, assignedGigster, pattern);
        assignedGigsterMatch.select(acceptedApplication.<Long>get("id")).where(cb.and(
            cb.equal(acceptedApplication.get("id"), job.get("acceptedApplicationId")),
            cb.or(assignedMatches.toArray(new Predicate[0]))
        ));
        matches.add(cb.exists(assignedGigsterMatch));

        Long numericId = parseNumericReportSearch(search);
        if (numericId != null) {
            matches.add(cb.equal(root.get("id"), numericId));
            matches.add(cb.equal(root.get("chatThreadId"), numericId));
            matches.add(cb.equal(job.get("id"), numericId));
            matches.add(cb.equal(application.get("id"), numericId));
            matches.add(cb.equal(reporter.get("id"), numericId));
            matches.add(cb.equal(target.get("id"), numericId));
            matches.add(cb.equal(client.get("id"), numericId));
            matches.add(cb.equal(gigster.get("id"), numericId));
            matches.add(cb.equal(job.get("acceptedApplicationId"), numericId));

            Subquery<Long> appellantIdMatch = query.subquery(Long.class);
            Root<Appeal> appealById = appellantIdMatch.from(Appeal.class);
            Join<Appeal, User> appellantById = appealById.join("appellant", JoinType.LEFT);
            appellantIdMatch.select(appealById.<Long>get("id")).where(cb.and(
                cb.equal(appealById.get("report").get("id"), root.get("id")),
                cb.equal(appellantById.get("id"), numericId)
            ));
            matches.add(cb.exists(appellantIdMatch));

            Subquery<Long> assignedGigsterIdMatch = query.subquery(Long.class);
            Root<Application> acceptedApplicationById = assignedGigsterIdMatch.from(Application.class);
            Join<Application, User> assignedGigsterById =
                acceptedApplicationById.join("applicant", JoinType.LEFT);
            assignedGigsterIdMatch.select(acceptedApplicationById.<Long>get("id")).where(cb.and(
                cb.equal(acceptedApplicationById.get("id"), job.get("acceptedApplicationId")),
                cb.equal(assignedGigsterById.get("id"), numericId)
            ));
            matches.add(cb.exists(assignedGigsterIdMatch));
        }

        return cb.or(matches.toArray(new Predicate[0]));
    }

    private void addUserTextMatches(List<Predicate> matches, CriteriaBuilder cb,
                                    Join<?, User> user, String pattern) {
        matches.add(containsText(cb, user.<String>get("email"), pattern));
        matches.add(containsText(cb, user.<String>get("firstName"), pattern));
        matches.add(containsText(cb, user.<String>get("lastName"), pattern));
        matches.add(containsText(cb, cb.concat(
            cb.concat(cb.coalesce(user.<String>get("firstName"), ""), " "),
            cb.coalesce(user.<String>get("lastName"), "")
        ), pattern));
        matches.add(containsText(cb, user.<String>get("barangay"), pattern));
        matches.add(containsText(cb, user.<String>get("city"), pattern));
    }

    private Predicate containsText(CriteriaBuilder cb, Expression<String> value, String pattern) {
        return cb.like(cb.lower(cb.coalesce(value, "")), pattern, '\\');
    }

    private String normalizeReportSearch(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim().replaceAll("\\s+", " ");
        if (normalized.matches("#\\s*\\d+")) {
            normalized = normalized.replaceFirst("^#\\s*", "");
        }
        return normalized.toLowerCase(Locale.ROOT);
    }

    private Long parseNumericReportSearch(String search) {
        if (!search.matches("\\d+")) {
            return null;
        }
        try {
            return Long.valueOf(search);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    @GetMapping("/reports/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public AdminReportDTO report(@PathVariable Long id) {
        Report r = reportRepo.findById(id).orElseThrow();
        return toAdminReportDto(r, true);
    }

    @PostMapping("/reports/{reportId}/resolve")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public AdminReportDTO resolveReport(@PathVariable Long reportId, @RequestBody ResolveReportRequest req) {
        Report r = reportRepo.findByIdForUpdate(reportId).orElseThrow(); // two admins at once: the second one sees the first answer
        String action = req.getAction() != null ? req.getAction().trim().toUpperCase() : "";

        // Idempotency: a report that already reached a terminal state is returned as-is so
        // duplicate clicks cannot count twice or post duplicate outcome messages.
        ReportStatus current = r.getStatus();
        boolean alreadyFinal = current == ReportStatus.REFUNDED
            || current == ReportStatus.RESOLVED
            || current == ReportStatus.REJECTED;

        boolean targetReport = r.getType() == ReportType.USER_REPORT || r.getType() == ReportType.LISTING_REPORT;
        if (!alreadyFinal) {
            if (targetReport && ("RESOLVE".equals(action) || "DISMISS".equals(action) || "REJECT".equals(action))) {
                // No refund and no appeal for these reports: the admin only closes them.
                r.setStatus("REJECT".equals(action) || "DISMISS".equals(action)
                    ? ReportStatus.REJECTED : ReportStatus.RESOLVED);
                if (Boolean.TRUE.equals(req.getDisableTarget()) && r.getTargetUser() != null) {
                    User target = r.getTargetUser();
                    boolean suspend = !Boolean.FALSE.equals(target.getEnabled());
                    target.setEnabled(false);
                    target.setTokenVersion((target.getTokenVersion() == null ? 0 : target.getTokenVersion()) + 1);
                    target.setUpdatedAt(ManilaTime.now());
                    userRepo.save(target);
                    adminAuditService.record("SUSPEND_USER_FROM_REPORT", "USER", target.getId(),
                        "report #" + reportId);
                    if (suspend) suspensions.stopWork(target);
                }
            } else if (targetReport) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action must be RESOLVE or DISMISS");
            } else if (r.getType() == ReportType.CHAT_REPORT && "RESOLVE".equals(action)) {
                r.setStatus(ReportStatus.RESOLVED);
            } else if (r.getType() == ReportType.CHAT_REPORT && "REJECT".equals(action)) {
                r.setStatus(ReportStatus.REJECTED);
            } else if (r.getType() == ReportType.CHAT_REPORT) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action must be RESOLVE or REJECT");
            } else if ("CONFIRM".equals(action)) {
                strikes.confirm(r);
            } else if ("REJECT".equals(action)) {
                r.setStatus(ReportStatus.REJECTED);
            } else {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action must be CONFIRM or REJECT");
            }

            if (req.getNote() != null && !req.getNote().isBlank()) {
                r.setAdminNote(req.getNote());
            }

            // Close the appeal window and settle any linked appeal.
            if (r.getAppealDeadline() != null && r.getAppealDeadline().isAfter(ManilaTime.now())) {
                r.setAppealDeadline(ManilaTime.now());
            }
            appealRepo.findByReportId(r.getId()).ifPresent(appeal -> {
                // The reported party files the appeal: rejecting the report upholds the appeal,
                // while confirming the report denies it.
                appeal.setStatus("REJECT".equals(action) ? AppealStatus.APPROVED : AppealStatus.REJECTED);
                appeal.setReviewedAt(ManilaTime.now());
                appealRepo.save(appeal);
            });

            reportRepo.save(r);
            if (!targetReport) {
                chatNotificationService.postReportOutcome(r);
            } else {
                boolean acted = r.getStatus() == ReportStatus.RESOLVED;
                notifications.notify(r.getReporter(), null, com.wegotcha.backend.domain.NotificationType.REPORT, "Report reviewed",
                    acted ? "We reviewed your report and took action. Thanks for letting us know."
                        : "We reviewed your report and found no violation.", null, "report-reviewed:" + reportId);
            }
            adminAuditService.record("RESOLVE_REPORT", "REPORT", reportId, action);
        }

        return toAdminReportDto(r, true);
    }

    // ---------- Mappers ----------

    private AdminUserDTO toAdminUserDto(User u) {
        return AdminUserDTO.builder()
            .id(u.getId())
            .email(u.getEmail())
            .firstName(u.getFirstName())
            .lastName(u.getLastName())
            .fullName(fullName(u))
            .gcashAccountName(u.getGcashAccountName())
            .role(u.getRole())
            .barangay(u.getBarangay())
            .city(u.getCity())
            .profileImage(u.getProfileImage())
            .gigCoins(u.getGigCoins() != null ? u.getGigCoins() : 0)
            .completedGigs(u.getCompletedGigs() != null ? u.getCompletedGigs() : 0)
            .ratingAverage(u.getRatingAverage() != null ? u.getRatingAverage() : 0.0)
            .enabled(u.getEnabled() != null ? u.getEnabled() : Boolean.TRUE)
            .isMerchant(merchantRepo.findByOwnerIdAndClosedAtIsNull(u.getId()).isPresent())
            .isServiceProvider(serviceProviderRepo.findByOwnerIdAndClosedAtIsNull(u.getId()).isPresent())
            .createdAt(u.getCreatedAt())
            .build();
    }

    private AdminApplicationDTO toAdminApplicationDto(Application a) {
        JobPost job = a.getJob();
        User applicant = a.getApplicant();
        User poster = job != null ? job.getPoster() : null;
        return AdminApplicationDTO.builder()
            .id(a.getId())
            .gigId(job != null ? job.getId() : null)
            .gigTitle(job != null ? job.getTitle() : null)
            .barangay(job != null ? job.getBarangay() : null)
            .city(job != null ? job.getCity() : null)
            .gigAmount(job != null ? job.getAmount() : null)
            .compensationType(job != null ? job.getCompensationType() : null)
            .gigStatus(job != null ? job.getStatus() : null)
            .applicantId(applicant != null ? applicant.getId() : null)
            .applicantName(fullName(applicant))
            .applicantEmail(applicant != null ? applicant.getEmail() : null)
            .posterId(poster != null ? poster.getId() : null)
            .posterName(fullName(poster))
            .posterEmail(poster != null ? poster.getEmail() : null)
            .status(a.getStatus() != null ? a.getStatus() : ApplicationStatus.PENDING)
            .createdAt(a.getCreatedAt())
            .build();
    }

    private AdminGigDTO toAdminGigDto(JobPost j) {
        User poster = j.getPoster();
        UserSummaryDTO posterSummary = poster != null ? UserMapper.toSummary(poster) : null;

        AdminGigDTO d = new AdminGigDTO();
        d.setId(j.getId());
        d.setTitle(j.getTitle());
        d.setDescription(j.getDescription());
        d.setCategory(j.getCategory());
        d.setCompensationType(j.getCompensationType());
        d.setAmount(j.getAmount());
        d.setPaymentMethods(j.getPaymentMethods());
        d.setBarangay(j.getBarangay());
        d.setCity(j.getCity());
        d.setLandmark(j.getLandmark());
        d.setTiming(j.getTiming());
        d.setScheduledAt(j.getScheduledAt());
        d.setEstimatedDuration(j.getEstimatedDuration());
        d.setStatus(j.getStatus());
        d.setPoster(posterSummary);
        d.setApplicantCount(j.getApplicantCount());
        d.setAcceptedApplicationId(j.getAcceptedApplicationId());
        d.setImages(j.getImages());
        d.setCardColor(j.getCardColor());
        d.setCardDesign(j.getCardDesign());
        d.setCreatedAt(j.getCreatedAt());
        d.setUpdatedAt(j.getUpdatedAt());
        d.setIsNegotiable(j.getIsNegotiable());
        d.setReportedByMe(false);
        d.setSourceType(j.getSourceType());
        d.setVisibility(j.getVisibility());
        d.setTargetProviderId(j.getTargetProviderId());
        d.setOrderItems(j.getOrderItems());
        d.setItemSubtotal(j.getItemSubtotal());
        d.setServiceFee(j.getServiceFee());
        d.setPosterName(posterSummary != null ? posterSummary.getFullName() : null);
        d.setPosterEmail(poster != null ? poster.getEmail() : null);
        d.setArrivedAt(j.getArrivedAt());
        d.setFlagReason(j.getFlaggedAt() == null ? null : j.getFlagReason());
        d.setFlaggedAt(j.getFlaggedAt());
        d.setHoursWorked(j.getHoursWorked());
        return d;
    }

    private AdminGigDTO toAdminGigDetailDto(JobPost job) {
        AdminGigDTO dto = toAdminGigDto(job);
        User poster = job.getPoster();
        if (poster != null) {
            dto.setPosterPhone(poster.getPhone());
            dto.setPosterEnabled(poster.getEnabled());
        }

        Long acceptedApplicationId = job.getAcceptedApplicationId();
        if (acceptedApplicationId != null) {
            applicationRepo.findById(acceptedApplicationId)
                .filter(application -> application.getJob() != null
                    && job.getId().equals(application.getJob().getId()))
                .ifPresent(application -> {
                    User gigster = application.getApplicant();
                    if (gigster != null) {
                        dto.setAssignedGigsterName(fullName(gigster));
                        dto.setAssignedGigsterEmail(gigster.getEmail());
                        dto.setAssignedGigsterPhone(gigster.getPhone());
                    }
                    dto.setAssignedApplicationStatus(application.getStatus());
                });
        }
        return dto;
    }

    private AdminReportDTO toAdminReportDto(Report r, boolean includeAppeal) {
        AdminReportDTO d = AdminReportDTO.builder()
            .id(r.getId())
            .reporterId(r.getReporter() != null ? r.getReporter().getId() : null)
            .reporterName(fullName(r.getReporter()))
            .targetUserId(r.getTargetUser() != null ? r.getTargetUser().getId() : null)
            .targetName(fullName(r.getTargetUser()))
            .riderId(r.getTargetUser() != null
                ? partnerRiderRepo.findByUserId(r.getTargetUser().getId()).map(PartnerRider::getId).orElse(null)
                : null)
            .jobId(r.getJob() != null ? r.getJob().getId() : null)
            .jobTitle(r.getJob() != null ? r.getJob().getTitle() : null)
            .applicationId(r.getApplication() != null ? r.getApplication().getId() : null)
            .type(r.getType() != null ? r.getType() : ReportType.GIG_REPORT)
            .targetKind(r.getTargetKind())
            .targetId(r.getTargetId())
            .chatThreadId(r.getChatThreadId())
            .chatSnapshot(r.getChatSnapshot())
            .chatPhotos(stillThere(r.getChatPhotos()))
            .reason(r.getReason())
            .note(r.getNote())
            .adminNote(r.getAdminNote())
            .status(r.getStatus())
            .reportedAt(r.getReportedAt())
            .appealDeadline(r.getAppealDeadline())
            .appealedAt(r.getAppealedAt())
            .refunded(r.getRefunded())
            .refundedAt(r.getRefundedAt())
            .build();

        if (includeAppeal) {
            appealRepo.findByReportId(r.getId()).ifPresent(a -> {
                d.setAppealReason(a.getReason());
                d.setAppealStatus(a.getStatus());
                List<AppealEvidence> evidence = a.getEvidence();
                if (evidence != null && !evidence.isEmpty()) {
                    d.setAppealEvidences(evidence.stream()
                        .sorted(Comparator.comparing(AppealEvidence::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                        .map(e -> AppealEvidenceDTO.builder()
                            .id(e.getId())
                            .name(e.getName())
                            .type(e.getType())
                            .size(e.getSize())
                            .url(e.getUrl())
                            .build())
                        .collect(Collectors.toList()));
                }
            });
        }
        return d;
    }

    private List<String> stillThere(List<String> links) {
        if (links == null || links.isEmpty()) return List.of();
        java.util.Set<String> live = new java.util.HashSet<>(chatPhotoRepo.findUrlsStillThere(links));
        return links.stream().filter(live::contains).toList();
    }

    private static String fullName(User u) {
        if (u == null) return null;
        String first = u.getFirstName() != null ? u.getFirstName() : "";
        String last = u.getLastName() != null ? u.getLastName() : "";
        return (first + " " + last).trim();
    }

    private static String blankToEmpty(String s) {
        return s != null && !s.isBlank() ? s : "";
    }

    private static ApplicationStatus parseApplicationStatus(String value) {
        if (value == null || value.isBlank() || "ALL".equalsIgnoreCase(value.trim())) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if ("DECLINED".equals(normalized)) {
            return ApplicationStatus.REJECTED;
        }
        try {
            return ApplicationStatus.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid application status");
        }
    }

    private static java.time.LocalDate parseDay(String s) {
        if (s.isBlank()) return null;
        try {
            return java.time.LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a date like 2027-01-31");
        }
    }

    static LocalDateTime parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDateTime.parse(s);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(s).atZoneSameInstant(ADMIN_DATE_ZONE).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return Instant.parse(s).atZone(ADMIN_DATE_ZONE).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date/time filter");
    }

    static void validateDateRange(LocalDateTime start, LocalDateTime end) {
        if (start != null && end != null && !start.isBefore(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start date must be before end date");
        }
    }

    private static void validateTimeRange(Integer startSeconds, Integer endSeconds) {
        if (startSeconds != null && (startSeconds < 0 || startSeconds >= 24 * 60 * 60)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid start time filter");
        }
        if (endSeconds != null && (endSeconds < 0 || endSeconds > 24 * 60 * 60)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid end time filter");
        }
        if (startSeconds != null && endSeconds != null && startSeconds > endSeconds) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start time must be before end time");
        }
    }

    private static String timeKey(Integer seconds) {
        if (seconds == null) seconds = 0;
        int hour = seconds / 3600;
        int minute = seconds % 3600 / 60;
        int second = seconds % 60;
        return String.format(Locale.ROOT, "%02d%02d%02d.000000", hour, minute, second);
    }

    private static void addTimeRangePredicates(
        List<Predicate> predicates,
        CriteriaBuilder cb,
        Expression<LocalDateTime> timestamp,
        Integer startSeconds,
        Integer endSeconds,
        boolean endInclusive
    ) {
        if (startSeconds == null && endSeconds == null) return;
        Expression<String> timeOfDay = cb.function(
            "to_char",
            String.class,
            timestamp,
            cb.literal("HH24MISS.US")
        );
        if (startSeconds != null) {
            predicates.add(cb.greaterThanOrEqualTo(timeOfDay, timeKey(startSeconds)));
        }
        if (endSeconds != null) {
            predicates.add(endInclusive
                ? cb.lessThanOrEqualTo(timeOfDay, timeKey(endSeconds))
                : cb.lessThan(timeOfDay, timeKey(endSeconds)));
        }
    }
}