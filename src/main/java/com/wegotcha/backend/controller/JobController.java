package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.NearSort;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.ApplicationMapper;
import com.wegotcha.backend.mapper.GigsterServiceMapper;
import com.wegotcha.backend.repository.GigsterServiceRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.repository.ReportRepository;
import com.wegotcha.backend.repository.ReviewRepository;
import com.wegotcha.backend.repository.MerchantRepository;
import com.wegotcha.backend.repository.MerchantProductRepository;
import com.wegotcha.backend.repository.ServiceProviderRepository;
import com.wegotcha.backend.repository.ServicePackageRepository;
import com.wegotcha.backend.service.ServiceFee;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.wegotcha.backend.service.GigCoinLedgerService;
import com.wegotcha.backend.service.SystemSettingsService;

@RestController
@RequestMapping("/api/v1/jobs")
@RequiredArgsConstructor
public class JobController {
    public static final String ERRANDS_MSG = "Errands and delivery are handled by Partner Riders — use Delivery instead";

    private static final double MAX_GIG_AMOUNT = 1_000_000;

    private static final Logger log = LoggerFactory.getLogger(JobController.class);
    private final JobPostRepository jobRepo;
    private final UserRepository userRepo;
    private final ApplicationRepository applicationRepo;
    private final ReportRepository reportRepo;
    private final ReviewRepository reviewRepo;
    private final CurrentUser currentUser;
    private final com.wegotcha.backend.service.ChatNotificationService chatNotificationService;
    private final MerchantRepository merchantRepo;
    private final MerchantProductRepository merchantProductRepo;
    private final ServiceProviderRepository serviceProviderRepo;
    private final ServicePackageRepository servicePackageRepo;
    private final GigsterServiceRepository gigsterServiceRepo;
    private final SystemSettingsService systemSettingsService;
    private final GigCoinLedgerService gigCoinLedgerService;
    private final com.wegotcha.backend.service.LowBalanceNotifier lowBalance;
    private final com.wegotcha.backend.service.JobCompletionService jobCompletionService;
    private final org.springframework.context.ApplicationEventPublisher publisher;
    private final com.wegotcha.backend.service.BlockService blockService;
    private final com.wegotcha.backend.service.BusinessStaffService staff;
    private final com.wegotcha.backend.service.OpenFees openFees;
    private final com.wegotcha.backend.service.GigHappenedService happenedService;

    @GetMapping
    public Page<JobPostDTO> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) JobCategory category,
            @RequestParam(required = false) String barangay,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) Double minPay,
            @RequestParam(required = false) List<CompensationType> compensationTypes,
            @RequestParam(required = false) List<JobTiming> timing,
            @RequestParam(required = false) Boolean isNegotiable,
            @RequestParam(required = false) Double maxKm,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean saved) {
        Pageable pageable = PageRequest.of(
            Math.max(0, page),
            Math.min(size, 50)); // searchOpenJobs sorts: near home first, then urgent, dated, flexible, newest first
        boolean nearest = "nearest".equals(sort);
        User viewer = currentUser.getOrNull();
        boolean isAdmin = viewer != null && viewer.getRole() == Role.ADMIN;
        Long providerId = viewer == null ? null : serviceProviderRepo.findByOwnerId(viewer.getId())
            .map(ServiceProvider::getId).orElse(null);
        boolean hasHome = NearSort.hasHome(viewer);
        Page<JobPostDTO> jobPage = jobRepo.searchOpenJobs(
                q != null && !q.isBlank() ? q : "",
                category,
                barangay != null && !barangay.isBlank() ? barangay : "",
                city != null && !city.isBlank() ? city : "",
                minPay,
                compensationTypes,
                timing == null || timing.isEmpty() ? null : timing,
                isNegotiable,
                ManilaTime.now(),
                viewer != null ? viewer.getId() : null,
                providerId,
                isAdmin,
                hasHome ? viewer.getHomeLat() : 0,
                hasHome ? viewer.getHomeLng() : 0,
                hasHome ? NearSort.lngScale(viewer.getHomeLat()) : 1,
                !hasHome ? JobPostRepository.ANYWHERE : nearest ? -1 : NearSort.squaredDegrees(NearSort.LOCAL_KM),
                com.wegotcha.backend.service.FavoriteService.savedBy(saved, viewer),
                // shortcut: a distance filter looks at the 200 nearest gigs; move it into SQL if one area has more open at once.
                maxKm == null && !nearest ? pageable : PageRequest.of(0, 200))
            .map(j -> toDto(j, viewer));
        java.util.Set<Long> blocked = viewer == null ? java.util.Set.of() : blockService.blockedEitherWay(viewer.getId());
        if (maxKm != null || nearest) {
            java.util.List<JobPostDTO> near = jobPage.getContent().stream()
                .filter(dto -> maxKm == null || (dto.getDistanceKm() != null && dto.getDistanceKm() <= maxKm))
                .filter(dto -> dto.getPoster() == null || !blocked.contains(dto.getPoster().getId()))
                // A gig without a distance goes last; equal distances keep the feed order.
                .sorted(nearest ? java.util.Comparator.comparing(JobPostDTO::getDistanceKm, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())) : (a, b) -> 0)
                .toList();
            int from = (int) Math.min(pageable.getOffset(), near.size());
            return new org.springframework.data.domain.PageImpl<>(
                near.subList(from, Math.min(from + pageable.getPageSize(), near.size())), pageable, near.size());
        }
        if (blocked.isEmpty()) return jobPage;
        // shortcut: the block is applied after the page is read, so a filtered page can come back short.
        java.util.List<JobPostDTO> visible = jobPage.getContent().stream()
            .filter(dto -> dto.getPoster() == null || !blocked.contains(dto.getPoster().getId()))
            .toList();
        return new org.springframework.data.domain.PageImpl<>(visible, pageable, jobPage.getTotalElements());
    }

    @GetMapping("/{id}")
    public JobPostDTO get(@PathVariable Long id) {
        JobPost job = jobRepo.findById(id).orElseThrow();
        if (!canView(job)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        // A blocked poster's gig reads as missing, except to someone already on it, so ongoing work stays reachable.
        User viewer = currentUser.getOrNull();
        if (viewer != null && job.getPoster() != null && !job.getPoster().getId().equals(viewer.getId())
                && !applicationRepo.existsByJobIdAndApplicantId(job.getId(), viewer.getId())) {
            blockService.hideIfBlocked(viewer, job.getPoster().getId());
        }
        JobPostDTO dto = toDto(job);
        if (viewer != null && job.getPoster() != null && blockService.isBlocked(viewer.getId(), job.getPoster().getId())) dto.getPoster().setActiveMinutesAgo(null);
        return dto;
    }

    @Transactional
    @PostMapping("/{id}/screen")
    public ScreeningUnlockResponse screen(@PathVariable Long id) {
        User authenticated = currentUser.requireNonAdmin();
        JobPost job = jobRepo.findByIdForUpdate(id).orElseThrow();
        if (job.getPoster() == null || !job.getPoster().getId().equals(authenticated.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the poster can unlock screening");
        }
        if (job.getSourceType() == GigSourceType.SERVICE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Service bookings do not use applicant screening");
        }

        User poster = userRepo.findByIdForUpdate(authenticated.getId()).orElseThrow();
        if (Boolean.TRUE.equals(job.getIsScreened())) {
            return screeningUnlockResponse(job, poster, job.getScreeningFeePaid() == null ? 0 : job.getScreeningFeePaid());
        }
        if (!applicationRepo.existsByJobIdAndStatusIn(id, List.of(
                ApplicationStatus.INVITED, ApplicationStatus.PENDING,
                ApplicationStatus.SCREENING, ApplicationStatus.OFFERED, ApplicationStatus.ACCEPTED))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This gig has no applicants to screen");
        }

        // Screening is free; fee fields stay 0 (old jobs keep their recorded fee).
        int fee = 0;
        job.setIsScreened(true);
        job.setScreeningFeePaid(fee);
        job.setScreeningUnlockedAt(ManilaTime.now());
        jobRepo.save(job);
        return screeningUnlockResponse(job, poster, fee);
    }

    @Transactional
    @PostMapping
    public JobPostDTO create(@jakarta.validation.Valid @RequestBody CreateJobPostRequest req) {
        User u = currentUser.requireNonAdmin();
        com.wegotcha.backend.service.PhoneCheckService.requirePhone(u);
        if (req.getCategory() == JobCategory.ERRANDS_DELIVERY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ERRANDS_MSG);
        }
        requireValidPayAndSchedule(req.getAmount(), req.getTiming(), req.getScheduledAt());
        validateImages(req.getImages());
        log.info("Creating gig with {} image(s)", req.getImages() != null ? req.getImages().size() : 0);
        PinDTO venue = Boolean.TRUE.equals(req.getNoVenue()) ? null : resolveVenuePin(req.getLocationLat(), req.getLocationLng(), u);
        int maxActive = systemSettingsService.getMaxActiveGigs();
        if (maxActive > 0) {
            userRepo.findByIdForUpdate(u.getId()); // lock the poster, so two posts at once cannot both take the last place
            if (jobRepo.countActiveGigs(u.getId()) >= maxActive) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "You've reached the limit for active gigs. Finish or cancel one to post another.");
            }
        }

        JobPost j = JobPost.builder()
            .title(req.getTitle()).description(req.getDescription()).category(req.getCategory())
            .compensationType(req.getCompensationType()).amount(req.getAmount()).paymentMethods(req.getPaymentMethods())
            .barangay(trimmed(req.getBarangay())).city(trimmed(req.getCity())).landmark(req.getLandmark())
            .locationLat(venue == null ? null : venue.getLat())
            .locationLng(venue == null ? null : venue.getLng())
            .timing(req.getTiming())
            .scheduledAt(req.getScheduledAt()).estimatedDuration(req.getEstimatedDuration())
            .images(req.getImages()).cardColor(req.getCardColor()).cardDesign(req.getCardDesign()).isNegotiable(req.getIsNegotiable())
            .poster(u).status(JobStatus.OPEN).gigPostCost(0).isScreened(false).build();
        jobRepo.save(j);
        publisher.publishEvent(new com.wegotcha.backend.service.GigPostedEvent(j.getId()));
        return toDto(j);
    }

    @Transactional
    @PostMapping("/from-service")
    public JobPostDTO createFromService(@Valid @RequestBody CreateServiceGigRequest req) {
        com.wegotcha.backend.service.PhoneCheckService.requirePhone(currentUser.requireNonAdmin());
        if (!systemSettingsService.isServicesEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Service bookings are currently disabled");
        }
        ServiceProvider provider = serviceProviderRepo.findWithPackagesById(req.getProviderId()).orElseThrow();
        if (!Boolean.TRUE.equals(provider.getIsVerified()) || !Boolean.TRUE.equals(provider.getIsActive())
                || CurrentUser.suspended(provider.getOwner())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This service provider is not currently approved for bookings");
        }
        if (!Boolean.TRUE.equals(provider.getIsAvailable())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This service provider is currently unavailable");
        }
        if (CurrentUser.paused(provider.getOwner())) throw new ResponseStatusException(HttpStatus.CONFLICT, "This service provider can't take bookings right now");
        if (provider.getOwner().getId().equals(currentUser.requireNonAdmin().getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot book your own service profile");
        }
        staff.refuseOwnWorkplace(BusinessKind.SERVICE, provider.getId(), currentUser.requireNonAdmin());
        requireNotBlocked(currentUser.requireNonAdmin().getId(), provider.getOwner().getId());
        requireFewBookings(currentUser.requireNonAdmin());
        Map<Long, ServicePackage> packagesById = provider.getPackages().stream()
            .collect(Collectors.toMap(ServicePackage::getId, item -> item));
        Set<Long> selectedIds = new java.util.HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        List<OrderItem> selectedPackages = new java.util.ArrayList<>();
        for (Long packageId : req.getPackageIds()) {
            if (!selectedIds.add(packageId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each service package may only be selected once");
            }
            ServicePackage item = packagesById.get(packageId);
            if (item == null || !Boolean.TRUE.equals(item.getIsActive())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A selected service package is unavailable");
            }
            total = total.add(BigDecimal.valueOf(item.getRate()));
            selectedPackages.add(new OrderItem(item.getId(), item.getName(), 1, item.getRate(), null));
        }
        requireValidSchedule(req.getTiming(), req.getScheduledAt());
        double serviceFee = total.setScale(2, RoundingMode.HALF_UP).doubleValue();
        if (serviceFee <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected service packages must have a positive rate");
        }
        int feePercent = ServiceFee.percent(provider.getCompletionFeePercent());
        long required = ServiceFee.amount(serviceFee, feePercent) + openFees.of(provider.getOwner().getId(), 0L);
        Integer providerBalance = provider.getOwner().getGigCoins();
        if (required > (providerBalance == null ? 0 : providerBalance)) {
            lowBalance.refused(provider.getOwner(), "bookings", "A customer tried to book " + provider.getName());
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This service provider can't take bookings right now");
        }
        User poster = currentUser.requireNonAdmin();
        JobCategory category = provider.getCategory() == ServiceCategory.CLEANING
            ? JobCategory.CLEANING : JobCategory.HOME_REPAIR;
        String packageNames = selectedPackages.stream().map(OrderItem::getProductName).collect(Collectors.joining(", "));
        String title = truncateTitle(provider.getName() + ": " + packageNames);
        PinDTO venue = resolveVenuePin(req.getLocationLat(), req.getLocationLng(), poster);
        JobPost job = JobPost.builder()
            .title(title)
            .description("Direct service booking with " + provider.getName() + ".")
            .category(category)
            .compensationType(CompensationType.FIXED)
            .amount(serviceFee)
            .paymentMethods(req.getPaymentMethods())
            .barangay(trimmed(req.getBarangay()))
            .city(trimmed(req.getCity()))
            .landmark(req.getLandmark())
            .timing(req.getTiming())
            .scheduledAt(req.getScheduledAt())
            .estimatedDuration(req.getEstimatedDuration())
            .isNegotiable(false) // partner services are fixed price
            .poster(poster)
            .status(JobStatus.OPEN)
            .sourceType(GigSourceType.SERVICE)
            .visibility(GigVisibility.DIRECT)
            .locationLat(venue == null ? null : venue.getLat())
            .locationLng(venue == null ? null : venue.getLng())
            .targetProviderId(provider.getId())
            .gigPostCost(0) // free for the client: the provider pays the service fee on completion
            .isScreened(true)
            .screeningFeePaid(0)
            .screeningUnlockedAt(ManilaTime.now())
            .orderItems(selectedPackages)
            .itemSubtotal(0.0)
            .serviceFee(serviceFee)
            .platformFeePercent(feePercent)
            .platformFee((double) ServiceFee.amount(serviceFee, feePercent))
            .applicantCount(1)
            .build();
        jobRepo.save(job);
        Application request = Application.builder()
            .job(job)
            .applicant(provider.getOwner())
            .pitch("Direct service booking request.")
            .status(ApplicationStatus.INVITED)
            .build();
        applicationRepo.save(request);
        chatNotificationService.postDirectServiceRequestNotice(request);
        return toDto(job);
    }

    @Transactional
    @PostMapping("/from-gigster")
    public JobPostDTO createFromGigster(@Valid @RequestBody CreateGigsterBookingRequest req) {
        User poster = currentUser.requireNonAdmin();
        com.wegotcha.backend.service.PhoneCheckService.requirePhone(poster);
        if (req.getGigsterId().equals(poster.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot book yourself");
        }
        requireFewBookings(poster);
        // Lock the gigster row so two fast taps cannot both pass the duplicate check below.
        User gigster = userRepo.findByIdForUpdate(req.getGigsterId()).orElseThrow();
        requireNotBlocked(poster.getId(), gigster.getId());
        if (CurrentUser.paused(gigster) || CurrentUser.suspended(gigster)) throw new ResponseStatusException(HttpStatus.CONFLICT, "This gigster can't take bookings right now");
        if (gigster.getIdVerifiedAt() == null) {
            lowBalance.idNeeded(gigster, "A customer tried to book you");
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This gigster can't take bookings right now");
        }
        Map<Long, GigsterService> servicesById = gigsterServiceRepo
            .findByOwnerIdOrderBySortOrderAscIdAsc(gigster.getId()).stream()
            .collect(Collectors.toMap(GigsterService::getId, item -> item));
        Set<Long> selectedIds = new java.util.HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        List<OrderItem> selectedServices = new java.util.ArrayList<>();
        for (Long serviceId : req.getServiceIds()) {
            if (!selectedIds.add(serviceId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each service may only be selected once");
            }
            GigsterService item = servicesById.get(serviceId);
            if (item == null || !Boolean.TRUE.equals(item.getIsActive())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A selected service is unavailable");
            }
            if (item.getSkill() == JobCategory.ERRANDS_DELIVERY) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ERRANDS_MSG);
            }
            total = total.add(BigDecimal.valueOf(item.getRate()));
            selectedServices.add(new OrderItem(item.getId(), item.getName(), 1, item.getRate(), null));
        }
        requireValidSchedule(req.getTiming(), req.getScheduledAt());
        double serviceFee = total.setScale(2, RoundingMode.HALF_UP).doubleValue();
        if (serviceFee <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected services must have a positive rate");
        }
        String gigsterName = ((gigster.getFirstName() != null ? gigster.getFirstName() : "") + " "
            + (gigster.getLastName() != null ? gigster.getLastName() : "")).trim();
        boolean alreadyBooked = jobRepo.findByPosterIdAndTargetGigsterIdAndStatusIn(
                poster.getId(), gigster.getId(), List.of(JobStatus.OPEN, JobStatus.IN_PROGRESS)).stream()
            .flatMap(open -> open.getOrderItems().stream())
            .anyMatch(item -> selectedIds.contains(item.getProductId()));
        if (alreadyBooked) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "You already have an open booking for this service with " + gigsterName);
        }
        com.wegotcha.backend.domain.SystemSettings s = systemSettingsService.getOrCreate();
        long gigsterRequired = ServiceFee.amount(serviceFee, s.getGigsterFeePercent())
            + openFees.of(gigster.getId(), 0L);
        if (gigsterRequired > (gigster.getGigCoins() == null ? 0 : gigster.getGigCoins())) {
            lowBalance.refused(gigster, "bookings", "A customer tried to book you");
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This gigster can't take bookings right now");
        }
        String serviceNames = selectedServices.stream().map(OrderItem::getProductName).collect(Collectors.joining(", "));
        PinDTO venue = resolveVenuePin(req.getLocationLat(), req.getLocationLng(), poster);
        JobPost job = JobPost.builder()
            .title(truncateTitle(gigsterName + ": " + serviceNames))
            .description("Direct booking with " + gigsterName + ".")
            .category(categoryOf(req.getServiceIds().stream().map(servicesById::get)))
            .compensationType(CompensationType.FIXED)
            .amount(serviceFee)
            .paymentMethods(req.getPaymentMethods())
            .barangay(trimmed(req.getBarangay()))
            .city(trimmed(req.getCity()))
            .landmark(req.getLandmark())
            .locationLat(venue == null ? null : venue.getLat())
            .locationLng(venue == null ? null : venue.getLng())
            .timing(req.getTiming())
            .scheduledAt(req.getScheduledAt())
            .estimatedDuration(req.getEstimatedDuration())
            .isNegotiable(Boolean.TRUE.equals(req.getIsNegotiable()))
            .poster(poster)
            .status(JobStatus.OPEN)
            .sourceType(GigSourceType.STANDARD)
            .visibility(GigVisibility.DIRECT)
            .targetGigsterId(gigster.getId())
            .gigPostCost(0)
            .isScreened(true)
            .screeningFeePaid(0)
            .screeningUnlockedAt(ManilaTime.now())
            .orderItems(selectedServices)
            .itemSubtotal(0.0)
            .serviceFee(serviceFee)
            .applicantCount(1)
            .build();
        jobRepo.save(job);
        Application request = Application.builder()
            .job(job)
            .applicant(gigster)
            .pitch("Direct booking request.")
            .status(ApplicationStatus.INVITED)
            .build();
        applicationRepo.save(request);
        chatNotificationService.postDirectServiceRequestNotice(request);
        return toDto(job);
    }

    private void requireFewBookings(User client) {
        userRepo.findByIdForUpdate(client.getId());
        SystemSettingsService.requireFewWaiting(systemSettingsService.getMaxWaitingBookings(), jobRepo.countWaitingBookings(client.getId()), "bookings");
    }

    private ApplicationDTO toApplicationDto(Application a) {
        ApplicationDTO dto = ApplicationMapper.toDto(a);
        dto.getApplicant().setSkills(GigsterServiceMapper.skillNames(
            gigsterServiceRepo.findByOwnerIdOrderBySortOrderAscIdAsc(a.getApplicant().getId())));
        return dto;
    }

    static JobCategory categoryOf(java.util.stream.Stream<GigsterService> booked) {
        return booked.map(GigsterService::getSkill)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(JobCategory.OTHER);
    }

    @Transactional
    @PutMapping("/{id}")
    public JobPostDTO update(@PathVariable Long id, @jakarta.validation.Valid @RequestBody UpdateJobPostRequest req) {
        // Row lock: a concurrent apply must not be overwritten by this full-row save.
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        User currentUserObj = currentUser.requireNonAdmin();
        if (!j.getPoster().getId().equals(currentUserObj.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the owner can edit this gig");
        }
        requireStatus(j, "Only an open gig can be edited", JobStatus.OPEN);
        // Partner services are fixed price: the client can edit the booking, but not what it costs.
        boolean fixedPrice = j.getSourceType() == GigSourceType.SERVICE;
        if (fixedPrice && !Objects.equals(req.getAmount(), j.getAmount())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This service has a fixed price");
        }
        List<Application> applied = applicationRepo.findByJobId(id);
        boolean priceChanged = !Objects.equals(req.getAmount(), j.getAmount())
            || (!fixedPrice && req.getCompensationType() != j.getCompensationType());
        boolean timeChanged = !Objects.equals(req.getScheduledAt(), j.getScheduledAt()) || req.getTiming() != j.getTiming();
        if (priceChanged && j.getTargetGigsterId() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The price of a booking changes only when both of you agree. Send a new price instead");
        }
        if (priceChanged && applied.stream().anyMatch(a -> a.getStatus() == ApplicationStatus.OFFERED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already offered this gig to someone, so the price can't change");
        }
        // A booking's amount is the sum of package rates and may be under the minimum: only check a changed amount.
        if (!Objects.equals(req.getAmount(), j.getAmount())) requireValidAmount(req.getAmount());
        requireValidSchedule(req.getTiming(), req.getScheduledAt());
        if (req.getCategory() == JobCategory.ERRANDS_DELIVERY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ERRANDS_MSG);
        }
        String detailsBefore = details(j);
        j.setTitle(req.getTitle()); j.setDescription(req.getDescription()); j.setCategory(req.getCategory());
        if (!fixedPrice) {
            j.setCompensationType(req.getCompensationType()); j.setIsNegotiable(req.getIsNegotiable());
        }
        j.setAmount(req.getAmount()); j.setPaymentMethods(req.getPaymentMethods());
        j.setBarangay(trimmed(req.getBarangay())); j.setCity(trimmed(req.getCity())); j.setLandmark(req.getLandmark());
        j.setTiming(req.getTiming());
        j.setScheduledAt(req.getScheduledAt()); j.setEstimatedDuration(req.getEstimatedDuration());
        validateImages(req.getImages());
        log.info("Updating gig id={} with {} image(s)", id, req.getImages() != null ? req.getImages().size() : 0);
        List<String> removed = j.getImages() == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(j.getImages());
        if (req.getImages() != null) removed.removeAll(req.getImages());
        removed.removeIf(Objects::isNull);
        j.setImages(req.getImages());
        if (!removed.isEmpty()) {
            publisher.publishEvent(new com.wegotcha.backend.service.PhotosReplacedEvent(currentUserObj.getId(),
                    com.wegotcha.backend.domain.PhotoUpload.Kind.GIG, removed));
        }
        // Older app versions send no color: keep the saved one.
        if (req.getCardColor() != null) j.setCardColor(req.getCardColor());
        if (req.getCardDesign() != null) j.setCardDesign(req.getCardDesign());
        applyVenueEdit(j, req);
        j.keepOpen();
        j.setUpdatedAt(ManilaTime.now());
        jobRepo.save(j);
        boolean detailsChanged = !detailsBefore.equals(details(j));
        if (priceChanged || timeChanged || detailsChanged) {
            String what = (priceChanged ? "New price: ₱" + String.format(java.util.Locale.US, "%,.0f", j.getAmount())
                    + (j.getCompensationType() == CompensationType.HOURLY ? " an hour." : ".") : "")
                + (priceChanged && timeChanged ? " " : "")
                + (timeChanged ? "New time: " + (j.getScheduledAt() == null ? (j.getTiming() == JobTiming.URGENT ? "today" : "any day")
                    : j.getScheduledAt().format(CHANGED_TIME)) + "." : "")
                + (detailsChanged ? (priceChanged || timeChanged ? " " : "") + "Open it to read the new details." : "");
            applied.forEach(a -> chatNotificationService.postGigChangedNotice(a, what));
        }
        return toDto(j);
    }

    /** Everything an applicant agreed to besides the price and the time. */
    private static String details(JobPost j) {
        java.util.function.Function<String, String> text = s -> s == null ? "" : s.trim();
        return String.join("\n", text.apply(j.getTitle()), text.apply(j.getDescription()), String.valueOf(j.getCategory()),
            text.apply(j.getBarangay()), text.apply(j.getCity()), text.apply(j.getLandmark()), j.getLocationLat() + "," + j.getLocationLng(),
            String.valueOf(j.getEstimatedDuration()), String.valueOf(Boolean.TRUE.equals(j.getIsNegotiable())),
            String.valueOf(j.getPaymentMethods() == null ? List.of() : j.getPaymentMethods().stream().map(String::valueOf).sorted().toList()),
            String.valueOf(j.getImages() == null ? List.of() : j.getImages()));
    }

    private static final java.time.format.DateTimeFormatter CHANGED_TIME = java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a", java.util.Locale.ENGLISH);

    /** Never null: installed apps before pin-only places split the city. */
    private static String trimmed(String s) {
        return s == null ? "" : s.trim();
    }

    /** The place is fixed once someone applies; omitting both fields keeps the stored place. */
    private void applyVenueEdit(JobPost j, UpdateJobPostRequest req) {
        boolean clear = Boolean.TRUE.equals(req.getNoVenue());
        boolean set = req.getLocationLat() != null || req.getLocationLng() != null;
        if (!clear && !set) return;
        if (j.getApplicantCount() != null && j.getApplicantCount() > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This gig already has applicants");
        }
        if (clear) {
            j.setLocationLat(null);
            j.setLocationLng(null);
            return;
        }
        GeoUtil.requireValidPin(req.getLocationLat(), req.getLocationLng(), true);
        j.setLocationLat(req.getLocationLat());
        j.setLocationLng(req.getLocationLng());
    }

    @GetMapping("/mine")
    public Page<JobPostDTO> mine(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        User viewer = currentUser.requireNonAdmin();
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(size, 50), Sort.by(Sort.Order.desc("createdAt")));
        Page<JobPost> jobs = jobRepo.findByPosterId(viewer.getId(), pageable);
        // Viewer resolved once: resolving it per row cost a query per gig.
        Page<JobPostDTO> mine = jobs.map(j -> toDto(j, viewer));
        com.wegotcha.backend.mapper.BookedMapper.fill(mine.getContent(), true, userRepo, gigsterServiceRepo, serviceProviderRepo);
        return mine;
    }

    /** The client closes the gig. The worker only says it is done: the client then has 24 hours to object (GigAutoCompleteService). */
    @Transactional
    @PostMapping("/{id}/complete")
    public JobPostDTO complete(@PathVariable Long id, @RequestBody(required = false) com.wegotcha.backend.dto.CompleteGigRequest body) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        User viewer = currentUser.requireNonAdmin();
        boolean client = j.getPoster().getId().equals(viewer.getId());
        boolean authorized = client;
        if (!authorized && j.getSourceType() == GigSourceType.SERVICE && j.getTargetProviderId() != null) {
            authorized = serviceProviderRepo.existsByIdAndOwnerId(j.getTargetProviderId(), viewer.getId());
        }
        if (!authorized && j.getTargetGigsterId() != null) {
            authorized = j.getTargetGigsterId().equals(viewer.getId());
        }
        if (!authorized && j.getAcceptedApplicationId() != null) {
            authorized = applicationRepo.findById(j.getAcceptedApplicationId())
                .filter(a -> a.getApplicant().getId().equals(viewer.getId())).isPresent();
        }
        User actor = viewer;
        if (!authorized) {
            User owner = staff.serviceOwner(viewer, j);
            if (owner != null) {
                staff.log(viewer, BusinessKind.SERVICE, j.getTargetProviderId(), owner, "Said \"" + j.getTitle() + "\" is done");
                authorized = true;
                actor = owner; // the client sees the business, not who pressed the button
            }
        }
        if (!authorized) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the poster or the assigned worker can complete this gig");
        }
        boolean first = j.getStatus() != JobStatus.COMPLETED;
        if (first) {
            com.wegotcha.backend.service.JobCompletionService.requireStarted(j);
            Double before = j.getHoursWorked();
            saveHours(j, body, client);
            // New hours are a new answer: the client gets the full 24 hours to object to them.
            if (!client && !java.util.Objects.equals(before, j.getHoursWorked())) j.setWorkerDoneAt(null);
        }
        if (first && !client) {
            if (j.getFlaggedAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Admin is checking this gig. Please wait.");
            if (j.getWorkerDoneAt() == null) {
                j.setWorkerDoneAt(ManilaTime.now());
                if (j.getFirstDoneAt() == null) j.setFirstDoneAt(j.getWorkerDoneAt());
                if (j.getAcceptedApplicationId() != null) {
                    User by = actor;
                    applicationRepo.findById(j.getAcceptedApplicationId()).ifPresent(a -> chatNotificationService.postWorkerDoneNotice(a, by));
                }
            }
            jobRepo.save(j);
            return toDto(j);
        }
        jobCompletionService.complete(j, viewer);
        if (first && j.getAcceptedApplicationId() != null) {
            User by = actor;
            applicationRepo.findById(j.getAcceptedApplicationId())
                .ifPresent(a -> chatNotificationService.postGigCompletedNotice(a, by));
        }
        return toDto(j);
    }

    /** An hourly gig needs its hours: the pay and the fee follow from them. The worker of an old app sends no body and is asked for them later. */
    private static void saveHours(JobPost j, com.wegotcha.backend.dto.CompleteGigRequest body, boolean client) {
        if (j.getCompensationType() != CompensationType.HOURLY || (body == null && !client)) return;
        Double hours = body == null || body.hours() == null ? j.getHoursWorked() : body.hours();
        com.wegotcha.backend.service.GigHappenedService.requireHours(hours);
        // The worker pays the fee for these hours, so the client may lower them but not raise them.
        if (client && j.getHoursWorked() != null && hours > j.getHoursWorked()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The worker wrote fewer hours than that. If the work took longer, tap Not finished yet so they can write the hours again.");
        }
        long sinceArrival = java.time.Duration.between(j.getArrivedAt(), ManilaTime.now()).toMinutes() / 60 + 1;
        if (client && j.getHoursWorked() == null && hours > sinceArrival) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The worker arrived less than " + sinceArrival + (sinceArrival == 1 ? " hour" : " hours") + " ago. If the work took longer, ask them to tap The work is done and write the hours first.");
        }
        j.setHoursWorked(hours);
    }

    /** After this many, the next one goes to an admin. */
    private static final int NOT_FINISHED_TIMES = 2;

    /** Nobody used the arrival code: the client or the worker says if the gig happened. Hours are for hourly gigs. */
    @Transactional
    @PostMapping("/{id}/happened")
    public JobPostDTO happened(@PathVariable Long id, @Valid @RequestBody HappenedRequest body) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        User viewer = currentUser.requireNonAdmin();
        boolean client = j.getPoster().getId().equals(viewer.getId());
        User by = viewer;
        if (!client && !isHired(j, viewer)) {
            by = staff.serviceOwner(viewer, j); // the client sees the business, not who pressed the button
            if (by == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the client or the worker can answer this");
            staff.log(viewer, BusinessKind.SERVICE, j.getTargetProviderId(), by, "Said \"" + j.getTitle() + "\" " + (body.happened() ? "happened" : "did not happen"));
        }
        happenedService.answer(j, client, body.happened(), body.hours(), by);
        return toDto(j);
    }

    public record HappenedRequest(@jakarta.validation.constraints.NotNull Boolean happened, Double hours) {}

    private boolean isHired(JobPost j, User viewer) {
        return j.getAcceptedApplicationId() != null && applicationRepo.findById(j.getAcceptedApplicationId())
            .filter(a -> a.getApplicant().getId().equals(viewer.getId())).isPresent();
    }

    /** The client stops the gig from closing by itself; the worker is told. */
    @Transactional
    @PostMapping("/{id}/not-finished")
    public JobPostDTO notFinished(@PathVariable Long id) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        if (!j.getPoster().getId().equals(currentUser.requireNonAdmin().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the poster can say this");
        }
        requireStatus(j, "This gig is already closed", JobStatus.IN_PROGRESS);
        if (j.getArrivedAt() == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "The work has not started yet");
        java.time.LocalDateTime now = ManilaTime.now();
        if (j.getFlaggedAt() != null) return toDto(j);
        // A second tap on the same answer is not another "not finished".
        if (j.getWorkerDoneAt() == null && j.getNotFinishedAt() != null && j.getNotFinishedAt().isAfter(now.minusDays(1))) return toDto(j);
        j.setNotFinishedCount(j.getNotFinishedCount() + 1);
        if (j.getNotFinishedCount() > NOT_FINISHED_TIMES) j.flag(JobPost.NOT_FINISHED);
        j.setNotFinishedAt(now);
        j.setWorkerDoneAt(null);
        j.setHoursWorked(null);
        j.setHoursAskedAt(null);
        jobRepo.save(j);
        if (j.getAcceptedApplicationId() != null) {
            applicationRepo.findById(j.getAcceptedApplicationId()).ifPresent(chatNotificationService::postNotFinishedNotice);
        }
        return toDto(j);
    }

    /** The poster answers "Still need help?" with yes. */
    @Transactional
    @PostMapping("/{id}/still-open")
    public JobPostDTO stillOpen(@PathVariable Long id) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        if (!j.getPoster().getId().equals(currentUser.requireNonAdmin().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the poster can keep this gig open");
        }
        requireStatus(j, "This gig is already closed", JobStatus.OPEN);
        j.keepOpen();
        jobRepo.save(j);
        return toDto(j);
    }

    @Transactional
    @PostMapping("/{id}/cancel")
    public JobPostDTO cancel(@PathVariable Long id, @RequestBody(required = false) com.wegotcha.backend.dto.CancelStayRequest body) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        // Only the poster can cancel
        User poster = currentUser.requireNonAdmin();
        if (!j.getPoster().getId().equals(poster.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the poster can cancel this gig");
        }
        requireStatus(j, "This gig can no longer be cancelled", JobStatus.OPEN, JobStatus.IN_PROGRESS);
        if (j.getFirstDoneAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "The worker said the work is done, so you can't cancel. If it is not done, tap Not finished yet.");
        if (j.waitsForAnswer()) throw new ResponseStatusException(HttpStatus.CONFLICT, "This gig is being checked, so you can't cancel it now");
        // The worker already travelled there, so they and an admin are told why. An app from before this sends no body.
        boolean arrived = j.getArrivedAt() != null, unused = j.startedUnused();
        String reason = !(arrived || unused) || body == null || body.getReason() == null ? "" : body.getReason().trim();
        // Apps from before this rule send a null reason here; only an empty one was really left out.
        if (unused && body != null && body.getReason() != null && reason.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The start time passed. Write why you are cancelling.");
        }
        if (arrived && body != null && reason.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The worker already arrived. Write why you are cancelling.");
        }
        if (reason.length() > 300) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reason must be 300 characters or fewer");

        // Refund the posting cost if no applicants have applied. A direct service booking always holds
        // the provider's request, so it is refunded until the provider accepts (which makes it IN_PROGRESS).
        int refund = com.wegotcha.backend.service.ServiceFee.postRefund(j, () -> applicationRepo.existsByJobId(id), systemSettingsService);
        if (refund > 0) {
            gigCoinLedgerService.creditUser(poster, refund, TransactionType.GIG_CANCEL_REFUND,
                "Gig cancellation refund for gig #" + j.getId(), j, poster.getEmail());
        }
        
        j.setStatus(JobStatus.CANCELLED); 
        j.setCancelledById(poster.getId());
        j.setUpdatedAt(ManilaTime.now());
        jobRepo.save(j);
        if (unused && j.getAcceptedApplicationId() != null) {
            applicationRepo.findById(j.getAcceptedApplicationId()).ifPresent(a -> happenedService.codeUnused(j, a, ManilaTime.now()));
        }
        applicationRepo.findByJobId(id).forEach(a -> chatNotificationService.postGigCancelledNotice(a, reason));
        if (arrived) {
            publisher.publishEvent(new com.wegotcha.backend.service.AdminAlerts.Alert(poster.getId(), "Cancelled after arrival",
                "cancelled \"" + j.getTitle() + "\" after the worker arrived. Reason: " + (reason.isEmpty() ? "none given" : reason), "/admin?tab=gigs", "late-cancel:" + id));
        }
        return toDto(j);
    }

@Transactional
    @PostMapping("/{id}/apply")
    public ApplicationDTO apply(@PathVariable Long id, @RequestBody(required = false) java.util.Map<String,String> body) {
    User u = currentUser.requireNonAdmin();
    JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
    if (!canView(j)) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    if (j.getPoster() != null && j.getPoster().getId().equals(u.getId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can't apply to your own gig");
    if (j.getPoster() != null) requireNotBlocked(u.getId(), j.getPoster().getId());
    requireStatus(j, "This gig is no longer open", JobStatus.OPEN);
    if (j.getPoster() != null && CurrentUser.suspended(j.getPoster())) throw new ResponseStatusException(HttpStatus.CONFLICT, "This gig is no longer open");
    requireNotPastDue(j);
    Application existing = applicationRepo.findFirstByJobIdAndApplicantIdAndStatusInOrderByCreatedAtDesc(
            id,
            u.getId(),
            List.of(ApplicationStatus.PENDING, ApplicationStatus.INVITED,
                ApplicationStatus.SCREENING, ApplicationStatus.OFFERED, ApplicationStatus.ACCEPTED))
        .orElse(null);
    if (existing != null) {
        return toApplicationDto(existing);
    }
        if (applicationRepo.countByJobIdAndApplicantIdAndStatusIn(id, u.getId(), List.of(ApplicationStatus.REJECTED, ApplicationStatus.CANCELLED)) >= 2) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already applied to this gig twice, so you can't apply again");
        }
        CurrentUser.requireIdVerified(u);
        CurrentUser.requireNotPaused(u);
        Application a = Application.builder().job(j).applicant(u)
            .pitch(body != null ? body.getOrDefault("pitch","") : "")
            .build();
        Double quote = parseQuote(body != null ? body.get("quoteAmount") : null);
        if (quote != null) a.propose(OfferEntry.Party.APPLICANT, quote, null); // opens the price negotiation
        applicationRepo.save(a);
        j.setApplicantCount((j.getApplicantCount()==null?0:j.getApplicantCount())+1);
        jobRepo.save(j);
        chatNotificationService.postApplicationNotice(a);
        return toApplicationDto(a);
    }

    private static void requireStatus(JobPost j, String message, JobStatus... allowed) {
        if (!java.util.Arrays.asList(allowed).contains(j.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, message);
        }
    }

    /** A gig whose scheduled time has passed is hidden from the feed, so it also stops taking pitches and invites. */
    /** A block in either direction stops bookings, invites and applications between the two users. */
    private void requireNotBlocked(Long a, Long b) {
        if (blockService.isBlocked(a, b)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "You cannot do this with a user you blocked, or who blocked you");
        }
    }

    private static void requireNotPastDue(JobPost j) {
        if (j.getScheduledAt() != null && j.getScheduledAt().isBefore(ManilaTime.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This gig's scheduled time has already passed");
        }
    }

    private void requireValidPayAndSchedule(Double amount, JobTiming timing, java.time.LocalDateTime scheduledAt) {
        requireValidAmount(amount);
        requireValidSchedule(timing, scheduledAt);
    }

    /** Same floor and ceiling the post-gig form enforces; the form is not a security boundary. */
    private void requireValidAmount(Double amount) {
        int min = systemSettingsService.getMinGigRate();
        if (amount == null || !Double.isFinite(amount) || amount < min) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The minimum gig rate is " + min);
        }
        if (amount > MAX_GIG_AMOUNT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be at most ₱1,000,000");
        }
    }

    static void requireValidSchedule(JobTiming timing, java.time.LocalDateTime scheduledAt) {
        if (timing != JobTiming.SCHEDULED) return;
        if (scheduledAt == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pick a date and time.");
        }
        if (scheduledAt.isBefore(ManilaTime.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot schedule a gig in the past.");
        }
    }

    /** Optional price the gigster asks for; blank means "at the posted budget". */
    private Double parseQuote(String raw) {
        if (raw == null || raw.isBlank()) return null;
        double value;
        try {
            value = Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quotation must be a number");
        }
        int min = systemSettingsService.getMinGigRate();
        if (!Double.isFinite(value) || value < min || value > MAX_GIG_AMOUNT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your price must be between ₱" + min + " and ₱1,000,000");
        }
        return Math.round(value * 100) / 100.0;
    }

@Transactional
    @PostMapping("/{id}/report-no-show")
    public JobPostDTO reportNoShow(@PathVariable Long id, @Valid @RequestBody(required = false) NoShowReportRequest req) {
        JobPost j = jobRepo.findByIdForUpdate(id).orElseThrow();
        User u = currentUser.requireNonAdmin();
        // Check if user is the poster
        if (!j.getPoster().getId().equals(u.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the poster can report no-show");
        }
        // A gigster who withdraws after being accepted cancels the job; that is exactly the case
        // the client must be able to report, so allow CANCELLED once someone was accepted.
        com.wegotcha.backend.service.ReportService.requireNoShowReportable(j, u.getId());
        if (j.getReportId() != null) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "A report already exists for this gig");
        }
        // Create report
        Report r = Report.builder()
            .reporter(u)
            .targetUser(j.getAcceptedApplicationId() != null 
                ? applicationRepo.findById(j.getAcceptedApplicationId()).map(Application::getApplicant).orElse(null)
                : null)
            .job(j)
            .application(j.getAcceptedApplicationId() != null 
                ? applicationRepo.findById(j.getAcceptedApplicationId()).orElse(null)
                : null)
            .reason(com.wegotcha.backend.service.ReportService.noShowReason(j, req, "client"))
            .note(com.wegotcha.backend.service.ReportService.noShowNote(req))
            .status(ReportStatus.PENDING)
            .reportedAt(ManilaTime.now())
            .appealDeadline(ManilaTime.now().plusHours(24))
            .build();
        reportRepo.save(r);
        // Update job with report info
        j.setReportId(r.getId());
        j.setReportedAt(ManilaTime.now());
        j.setAppealDeadline(ManilaTime.now().plusHours(24));
        jobRepo.save(j);
        chatNotificationService.postReportNotice(r, "Client");
        return toDto(j);
    }

    @Transactional
    @PostMapping("/{jobId}/invite-gigster")
    public ApplicationDTO inviteGigster(@PathVariable Long jobId, @RequestBody java.util.Map<String, Object> body) {
        User poster = currentUser.requireNonAdmin();
        JobPost j = jobRepo.findByIdForUpdate(jobId).orElseThrow();
        if (!j.getPoster().getId().equals(poster.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the poster can invite gigsters to this gig");
        }
        requireStatus(j, "This gig is no longer open", JobStatus.OPEN);
        requireNotPastDue(j);
        // A direct booking already belongs to one gigster; it is not a gig to invite others to.
        if (j.getVisibility() == GigVisibility.DIRECT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "You can't invite gigsters to a direct booking");
        }
        Object rawId = body != null ? body.get("id") : null;
        if (!(rawId instanceof Number)) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "A gigster id is required");
        }
        Long gigsterId = ((Number) rawId).longValue();
        if (gigsterId.equals(poster.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "You cannot invite yourself to your own gig");
        }
        User gigster = userRepo.findById(gigsterId).orElseThrow();
        requireNotBlocked(poster.getId(), gigster.getId());
        boolean alreadyInvited = applicationRepo.findByJobId(jobId).stream()
            .filter(a -> a.getApplicant() != null && gigsterId.equals(a.getApplicant().getId()))
            .anyMatch(a -> a.getStatus() == ApplicationStatus.INVITED
                || a.getStatus() == ApplicationStatus.PENDING
                || a.getStatus() == ApplicationStatus.SCREENING
                || a.getStatus() == ApplicationStatus.OFFERED
                || a.getStatus() == ApplicationStatus.ACCEPTED);
        if (alreadyInvited) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "That gigster has already been invited or applied");
        }
        if (applicationRepo.countByJobIdAndApplicantIdAndStatusIn(jobId, gigsterId, List.of(ApplicationStatus.REJECTED, ApplicationStatus.CANCELLED)) >= 2) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This gigster already said no to this gig twice");
        }
        Application a = Application.builder()
            .job(j)
            .applicant(gigster)
            .status(ApplicationStatus.INVITED)
            .build();
        applicationRepo.save(a);
        j.setApplicantCount((j.getApplicantCount() == null ? 0 : j.getApplicantCount()) + 1);
        j.keepOpen();
        jobRepo.save(j);
        chatNotificationService.postInvitationNotice(a.getId(), j.getId(), poster, gigster, j.getTitle());
        return toApplicationDto(a);
    }

    static final int GIGSTER_PAGE = 50; // the apps ask for the next page while a page comes back full

    @PostMapping("/search-nearby-gigsters")
    public SearchNearbyGigstersResponse searchNearbyGigsters(@RequestBody SearchNearbyGigstersRequest req) {
        User current = currentUser.getOrNull();
        Long currentUserId = current != null ? current.getId() : -1L;
        boolean anyLocation = Boolean.TRUE.equals(req.getAnyLocation());

        List<User> users;
        if (anyLocation) {
            users = userRepo.findNearbyByBarangayAndCity("", "", currentUserId, true);
        } else {
            String barangay = req.getBarangay() != null ? req.getBarangay()
                : (current != null ? current.getBarangay() : null);
            String city = req.getCity() != null ? req.getCity()
                : (current != null ? current.getCity() : null);
            if (barangay == null || barangay.isBlank() || city == null || city.isBlank()) {
                return new SearchNearbyGigstersResponse(List.of(), 0);
            }
            users = userRepo.findNearbyByBarangayAndCity(barangay, city, currentUserId, false);
        }
        if (current != null) {
            // Pages are cut below, after this, so every result count stays correct.
            java.util.Set<Long> blocked = blockService.blockedEitherWay(current.getId());
            if (!blocked.isEmpty()) users = users.stream().filter(u -> !blocked.contains(u.getId())).toList();
        }

        Map<Long, List<GigsterService>> servicesByOwner = users.isEmpty() ? Map.of()
            : gigsterServiceRepo.findByOwnerIdInAndIsActiveTrueOrderBySortOrderAscIdAsc(
                    users.stream().map(User::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(service -> service.getOwner().getId()));
        List<User> matching = users.stream()
            .filter(u -> req.getCategory() == null || servicesByOwner.getOrDefault(u.getId(), List.of()).stream()
                .anyMatch(service -> service.getSkill() != null
                    && service.getSkill().name().equals(normalizeCategoryToken(req.getCategory()))))
            .sorted(java.util.Comparator.comparing(User::getId))
            .toList();
        // Without a login only the first page is public, so nobody can copy the whole list.
        // shortcut: everyone is read before the page is cut; page it in SQL once there are thousands of gigsters.
        int page = req.getPage() == null ? 0 : Math.max(0, req.getPage());
        if (current == null && page > 0) matching = List.of();
        List<NearbyGigsterDTO> gigsters = matching.stream()
            .skip((long) page * GIGSTER_PAGE).limit(GIGSTER_PAGE)
            .map(u -> {
                List<GigsterService> services = servicesByOwner.getOrDefault(u.getId(), List.of());
                NearbyGigsterDTO dto = toNearbyGigsterDto(u, current,
                    services.stream().map(GigsterServiceMapper::toDto).toList(),
                    GigsterServiceMapper.skillNames(services));
                return dto;
            })
            .collect(Collectors.toList());
        return new SearchNearbyGigstersResponse(gigsters, current == null ? gigsters.size() : matching.size());
    }

    /** One person by a shared link, or from their name on a gig or chat: the same details as the Gigsters list. */
    @GetMapping("/gigsters/{id}")
    public NearbyGigsterDTO gigster(@PathVariable Long id) {
        User viewer = currentUser.getOrNull();
        User u = openProfile(id, viewer);
        List<GigsterService> services = gigsterServiceRepo.findByOwnerIdInAndIsActiveTrueOrderBySortOrderAscIdAsc(List.of(id));
        return toNearbyGigsterDto(u, viewer, services.stream().map(GigsterServiceMapper::toDto).toList(),
            GigsterServiceMapper.skillNames(services));
    }

    /** Public like store reviews, for people with a profile. shortcut: the latest 20, like ListingReviews. */
    @GetMapping("/gigsters/{id}/reviews")
    public Page<ReviewDTO> gigsterReviews(@PathVariable Long id) {
        openProfile(id, currentUser.getOrNull());
        return reviewRepo.findPersonal(id, PageRequest.of(0, 20)).map(ReviewController::view);
    }

    private User openProfile(Long id, User viewer) {
        blockService.hideIfBlocked(viewer, id);
        return userRepo.findById(id)
            .filter(found -> !Boolean.FALSE.equals(found.getEnabled()) && found.getRole() != Role.ADMIN)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This profile is not available."));
    }

    /** Venue pin: the request wins, then the poster's home pin, then no venue. */
    private PinDTO resolveVenuePin(Double lat, Double lng, User poster) {
        GeoUtil.requireValidPin(lat, lng, false);
        if (lat != null) return new PinDTO(lat, lng, null);
        if (poster.getHomeLat() != null && poster.getHomeLng() != null) {
            return new PinDTO(poster.getHomeLat(), poster.getHomeLng(), null);
        }
        return null;
    }

    /** Tolerates legacy labels like "Errands & Delivery" or "beauty grooming". */
    private static String normalizeCategoryToken(String value) {
        return value.trim().toUpperCase().replaceAll("[^A-Z0-9]+", "_");
    }

    private NearbyGigsterDTO toNearbyGigsterDto(User u, User viewer, List<GigsterServiceDTO> services, List<String> skills) {
        String fullName = ((u.getFirstName() != null ? u.getFirstName() : "") + " " +
            (u.getLastName() != null ? u.getLastName() : "")).trim();
        return NearbyGigsterDTO.builder()
            .id(u.getId())
            .fullName(fullName)
            .avatarUrl(u.getProfileImage())
            .bio(u.getBio())
            .barangay(u.getBarangay())
            .city(u.getCity())
            .distanceKm(viewer == null ? null
                : GeoUtil.approxKm(viewer.getHomeLat(), viewer.getHomeLng(), u.getHomeLat(), u.getHomeLng()))
            .ratingAverage(u.getRatingAverage() != null ? u.getRatingAverage() : 0.0)
            .ratingCount(u.getRatingCount() != null ? u.getRatingCount() : 0)
            .completedGigs(u.getCompletedGigs() != null ? u.getCompletedGigs() : 0)
            .phoneVerified(Boolean.TRUE.equals(u.getPhoneVerified()))
            .idVerified(u.getIdVerifiedAt() != null)
            .skills(skills)
            .availableDays(u.getAvailableDays() != null ? u.getAvailableDays() : List.of())
            .rateType(u.getRateType())
            .isNegotiable(Boolean.TRUE.equals(u.getIsNegotiable()))
            .services(services)
            .activeMinutesAgo(com.wegotcha.backend.common.Presence.minutesAgo(u))
            .build();
    }

    public void validateImages(List<String> images) {
        if (images == null) return;
        for (String image : images) {
            UploadUrl.requireUploadUrl(image, false);
            if (image != null && image.startsWith("data:image/")) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Base64 image data URLs are not allowed. Upload images via POST /api/v1/uploads/gig and submit the returned Cloudinary URL instead.");
            }
        }
    }

    

    private ScreeningUnlockResponse screeningUnlockResponse(JobPost job, User poster, int fee) {
        return ScreeningUnlockResponse.builder()
            .job(toDto(job))
            .currentBalance(poster.getGigCoins() == null ? 0 : poster.getGigCoins())
            .screeningFee(fee)
            .build();
    }

    private boolean canView(JobPost job) {
        if (job.getPoster() != null && job.getPoster().getRole() == Role.ADMIN) {
            User viewer = currentUser.getOrNull();
            return viewer != null && viewer.getRole() == Role.ADMIN;
        }
        if (job.getVisibility() == null || job.getVisibility() == GigVisibility.PUBLIC) return true;
        User viewer = currentUser.getOrNull();
        if (viewer == null) return false;
        if (viewer.getRole() == Role.ADMIN || job.getPoster().getId().equals(viewer.getId())) return true;
        if (job.getTargetGigsterId() != null && job.getTargetGigsterId().equals(viewer.getId())) return true;
        return job.getTargetProviderId() != null
            && (serviceProviderRepo.existsByIdAndOwnerId(job.getTargetProviderId(), viewer.getId())
                || staff.serviceOwner(viewer, job) != null);
    }

    private static String truncateTitle(String title) {
        return title.length() <= 200 ? title : title.substring(0, 200);
    }

    private JobPostDTO toDto(JobPost j) {
        return toDto(j, currentUser.getOrNull());
    }

    public JobPostDTO toDto(JobPost j, User viewer) {
        String first = j.getPoster().getFirstName() != null ? j.getPoster().getFirstName() : "";
        String last = j.getPoster().getLastName() != null ? j.getPoster().getLastName() : "";
        UserSummaryDTO poster = UserSummaryDTO.builder().id(j.getPoster().getId())
            .fullName((first + " " + last).trim())
            .avatarUrl(j.getPoster().getProfileImage()).barangay(j.getPoster().getBarangay()).city(j.getPoster().getCity())
            .phoneVerified(Boolean.TRUE.equals(j.getPoster().getPhoneVerified()))
            .idVerified(j.getPoster().getIdVerifiedAt() != null)
            .ratingAverage(j.getPoster().getRatingAverage() != null ? j.getPoster().getRatingAverage() : 0.0)
            .ratingCount(j.getPoster().getRatingCount() != null ? j.getPoster().getRatingCount() : 0)
            .activeMinutesAgo(com.wegotcha.backend.common.Presence.minutesAgo(j.getPoster()))
            .completedGigs(0).build();
        
        // Check if current user has reported this job
        boolean reportedByMe = false;
        if (j.getReportId() != null && viewer != null) {
            // Check if current user is the reporter
            reportedByMe = reportRepo.existsByIdAndReporterId(j.getReportId(), viewer.getId());
        }
        
        boolean seesPlace = canSeeVenue(j, viewer);
        boolean seesVenue = j.getLocationLat() != null && seesPlace;
        JobPostDTO dto = JobPostDTO.builder().id(j.getId()).title(j.getTitle()).description(j.getDescription())
            .category(j.getCategory()).compensationType(j.getCompensationType()).amount(j.getAmount())
            .paymentMethods(j.getPaymentMethods()).barangay(j.getBarangay()).city(j.getCity()).landmark(seesPlace ? j.getLandmark() : "")
            .timing(j.getTiming())
            .scheduledAt(j.getScheduledAt()).estimatedDuration(j.getEstimatedDuration()).status(j.getStatus())
            .poster(poster).applicantCount((int) applicationRepo.countByJobIdAndStatusNotIn(j.getId(), java.util.List.of(ApplicationStatus.CANCELLED, ApplicationStatus.REJECTED))).acceptedApplicationId(j.getAcceptedApplicationId())
            .images(j.getImages()).cardColor(j.getCardColor()).cardDesign(j.getCardDesign()).createdAt(j.getCreatedAt()).updatedAt(j.getUpdatedAt())
            .isNegotiable(j.getIsNegotiable()).reportedByMe(reportedByMe)
            .sourceType(j.getSourceType() != null ? j.getSourceType() : GigSourceType.STANDARD)
            .visibility(j.getVisibility() != null ? j.getVisibility() : GigVisibility.PUBLIC)
            .targetProviderId(j.getTargetProviderId())
            .targetGigsterId(j.getTargetGigsterId())
            .declinedAt(j.getDeclinedAt())
            .orderItems(j.getOrderItems() != null ? j.getOrderItems() : List.of())
            .itemSubtotal(j.getItemSubtotal() != null ? j.getItemSubtotal() : 0.0)
            .serviceFee(j.getServiceFee() != null ? j.getServiceFee() : 0.0)
            .platformFeePercent(j.getPlatformFeePercent())
            .platformFee(j.getPlatformFee() != null ? j.getPlatformFee() : 0.0)
            .clientTotal(clientTotal(j))
            .isScreened(Boolean.TRUE.equals(j.getIsScreened()))
            .screeningUnlockCost(0)
            .screeningFeePaid(j.getScreeningFeePaid())
            .screeningUnlockedAt(j.getScreeningUnlockedAt())
            .ownerPrompt(ownerPrompt(j, viewer))
            .location(seesVenue ? new PinDTO(j.getLocationLat(), j.getLocationLng(), null) : null)
            .hasPlace(j.getLocationLat() != null)
            .distanceKm(viewer == null ? null
                : GeoUtil.approxKm(viewer.getHomeLat(), viewer.getHomeLng(), j.getLocationLat(), j.getLocationLng()))
            .build();
        com.wegotcha.backend.mapper.ApplicationMapper.progress(dto, j);
        return dto;
    }

    private String ownerPrompt(JobPost j, User viewer) {
        if (viewer == null || j.getStatus() != JobStatus.OPEN || !j.getPoster().getId().equals(viewer.getId())) return null;
        if (j.getStillOpenAskedAt() != null) return "STILL_NEEDED";
        return j.getNoApplicantsAt() != null
            && applicationRepo.countByJobIdAndStatusNotIn(j.getId(), List.of(ApplicationStatus.INVITED)) == 0 ? "NO_APPLICANTS" : null;
    }

    /** Provider service jobs: service rate + saved service fee; null otherwise. */
    private static Double clientTotal(JobPost j) {
        double platformFee = j.getPlatformFee() == null ? 0 : j.getPlatformFee();
        if (j.getSourceType() != GigSourceType.SERVICE || j.getTargetProviderId() == null || platformFee <= 0
                || j.getAmount() == null) return null;
        return j.getAmount() + platformFee;
    }

    /**
     * The exact venue is for the poster, an admin, and the gigster or provider whose
     * application was accepted by both sides (set only in ApplicationController.hire), or that provider's staff.
     * The landmark follows the same rule.
     */
    private boolean canSeeVenue(JobPost j, User viewer) {
        if (viewer == null) return false;
        if (viewer.getRole() == Role.ADMIN || j.getPoster().getId().equals(viewer.getId())) return true;
        Long accepted = j.getAcceptedApplicationId();
        return accepted != null && applicationRepo.findById(accepted)
            .map(a -> a.getStatus() == ApplicationStatus.ACCEPTED
                && (a.getApplicant().getId().equals(viewer.getId()) || staff.serviceOwner(viewer, j) != null))
            .orElse(false);
    }
}
