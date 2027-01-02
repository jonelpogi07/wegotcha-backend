package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.BusinessKind;
import com.wegotcha.backend.domain.GigSourceType;
import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.ServicePackage;
import com.wegotcha.backend.domain.ServiceProvider;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.ServiceProviderMapper;
import com.wegotcha.backend.repository.ServicePackageRepository;
import com.wegotcha.backend.repository.ServiceProviderRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.wegotcha.backend.service.ListingPlace;
import com.wegotcha.backend.service.SystemSettingsService;

@RestController
@RequestMapping("/api/v1/service-providers")
@RequiredArgsConstructor
public class ServiceProviderController {
    private final ServiceProviderRepository providerRepo;
    private final ServicePackageRepository packageRepo;
    private final CurrentUser currentUser;
    private final SystemSettingsService systemSettingsService;
    private final com.wegotcha.backend.service.BlockService blockService;
    private final com.wegotcha.backend.service.BusinessStaffService staff;
    private final com.wegotcha.backend.repository.JobPostRepository jobRepo;
    private final org.springframework.context.ApplicationEventPublisher publisher;

    @GetMapping
    public Page<ServiceProviderDTO> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) com.wegotcha.backend.domain.ServiceCategory category,
            @RequestParam(required = false) String barangay,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) Boolean isAvailable,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean saved) {
        if (!systemSettingsService.isServicesEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Services feature is disabled");
        }
        User viewer = currentUser.getOrNull();
        return providerRepo.search(
                clean(q), category, clean(barangay), clean(city), isAvailable, blockService.hiddenOwnerIds(viewer),
                com.wegotcha.backend.service.FavoriteService.savedBy(saved, viewer),
                PageRequest.of(page, Math.min(size, 50), com.wegotcha.backend.common.NearSort.byHome(viewer,
                        com.wegotcha.backend.common.NearSort.privatePin("p.lat"), com.wegotcha.backend.common.NearSort.privatePin("p.lng"),
                        Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id")))))
            .map(provider -> ServiceProviderMapper.toDto(provider, false, viewer));
    }

    @GetMapping("/me")
    public ServiceProviderDTO mine() {
        Long ownerId = currentUser.requireNonAdmin().getId();
        return providerRepo.findWithPackagesById(providerRepo.findByOwnerIdAndClosedAtIsNull(ownerId)
                .map(ServiceProvider::getId).orElse(-1L))
            .map(ServiceProviderMapper::toOwnerDto)
            .orElse(null);
    }

    @GetMapping("/{id}")
    public ServiceProviderDTO get(@PathVariable Long id) {
        ServiceProvider provider = providerRepo.findWithPackagesById(id).orElseThrow();
        if ((!Boolean.TRUE.equals(provider.getIsVerified()) || !Boolean.TRUE.equals(provider.getIsActive())
                || provider.getOwner().getRole() == Role.ADMIN || CurrentUser.suspended(provider.getOwner()))
                && !canManageHiddenProfile(provider.getOwner().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        blockService.hideIfBlocked(currentUser.getOrNull(), provider.getOwner().getId());
        return ServiceProviderMapper.toDto(provider, true, currentUser.getOrNull());
    }

    @PostMapping
    @Transactional
    public ServiceProviderDTO create(@Valid @RequestBody CreateServiceProviderRequest request) {
        User owner = currentUser.requireNonAdmin();
        CurrentUser.requireIdVerified(owner);
        // One service page per owner: one they closed is opened again, so its reviews and bookings stay.
        ServiceProvider provider = providerRepo.findByOwnerId(owner.getId()).orElseGet(() -> ServiceProvider.builder().owner(owner).build());
        boolean again = provider.getClosedAt() != null;
        if (provider.getId() != null && !again) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a service provider profile");
        }
        GeoUtil.requireValidPin(request.getLat(), request.getLng(), false);
        UploadUrl.requireUploadUrl(request.getThumbnailImage(), false);
        provider.setName(request.getName().trim());
        provider.setBio(request.getBio());
        provider.setThumbnailImage(request.getThumbnailImage());
        provider.setCategory(request.getCategory());
        provider.setBarangay(request.getBarangay().trim());
        provider.setCity(request.getCity().trim());
        provider.setIsAvailable(request.getIsAvailable() != null ? request.getIsAvailable() : true);
        provider.setResponseTimeEstimate(request.getResponseTimeEstimate());
        provider.setStartingRate(request.getStartingRate() != null ? request.getStartingRate() : 350.0);
        provider.setLat(request.getLat());
        provider.setLng(request.getLng());
        if (again) {
            provider.setClosedAt(null);
            provider.setIsActive(true);
            provider.setIsVerified(false); // an admin looks at it again
            provider.setUpdatedAt(ManilaTime.now());
            publisher.publishEvent(new com.wegotcha.backend.service.AdminAlerts.Alert(owner.getId(), "New service to review", "wants to offer a service.",
                "/admin?tab=services", "service-new:" + provider.getId() + ":" + provider.getUpdatedAt()));
        }
        providerRepo.save(provider);
        return ServiceProviderMapper.toDto(provider, true);
    }

    @PutMapping("/{id}")
    @Transactional
    public ServiceProviderDTO update(@PathVariable Long id, @Valid @RequestBody UpdateServiceProviderRequest request) {
        ServiceProvider provider = getOwnedProvider(id);
        GeoUtil.requireValidPin(request.getLat(), request.getLng(), false);
        UploadUrl.requireUploadUrl(request.getThumbnailImage(), false);
        ListingPlace before = place(provider);
        if (request.getLat() != null) { // omitted pin keeps the existing one
            provider.setLat(request.getLat());
            provider.setLng(request.getLng());
        }
        provider.setName(request.getName().trim());
        provider.setBio(request.getBio());
        provider.setThumbnailImage(request.getThumbnailImage());
        provider.setCategory(request.getCategory());
        provider.setBarangay(request.getBarangay().trim());
        provider.setCity(request.getCity().trim());
        provider.setIsAvailable(request.getIsAvailable());
        provider.setResponseTimeEstimate(request.getResponseTimeEstimate());
        provider.setStartingRate(request.getStartingRate());
        provider.setUpdatedAt(ManilaTime.now());
        if (Boolean.TRUE.equals(provider.getIsVerified())) before.tellAdminsOfChange(place(provider), publisher, provider.getOwner().getId(), "service", "services", id);
        return ServiceProviderMapper.toDto(providerRepo.save(provider), true);
    }

    private static ListingPlace place(ServiceProvider p) { return new ListingPlace(p.getName(), p.getBarangay(), p.getCity(), p.getLat(), p.getLng()); }

    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        ServiceProvider provider = getOwnedProvider(id);
        providerRepo.findByIdForUpdate(id);
        if (jobRepo.existsByTargetProviderIdAndSourceTypeAndStatusIn(id, GigSourceType.SERVICE, java.util.List.of(JobStatus.OPEN, JobStatus.IN_PROGRESS))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This service still has open bookings. Finish or cancel them first");
        }
        staff.forget(BusinessKind.SERVICE, id);
        if (jobRepo.existsByTargetProviderIdAndSourceType(id, GigSourceType.SERVICE)) { // old bookings still point to it
            provider.setIsActive(false);
            provider.setClosedAt(ManilaTime.now());
            provider.setUpdatedAt(ManilaTime.now());
            providerRepo.save(provider);
        } else {
            providerRepo.delete(provider);
        }
    }

    @PostMapping("/{id}/packages")
    @Transactional
    public ServicePackageDTO addPackage(@PathVariable Long id, @Valid @RequestBody ServicePackageRequest request) {
        ServiceProvider provider = getOwnedProvider(id);
        return ServiceProviderMapper.toPackageDto(packageRepo.save(newPackage(provider, request)));
    }

    @PutMapping("/{id}/packages/{packageId}")
    @Transactional
    public ServicePackageDTO updatePackage(@PathVariable Long id, @PathVariable Long packageId,
                                           @Valid @RequestBody ServicePackageRequest request) {
        ServiceProvider provider = getOwnedProvider(id);
        ServicePackage item = packageRepo.findByIdAndProviderId(packageId, provider.getId()).orElseThrow();
        UploadUrl.requireUploadUrl(request.getImage(), false);
        item.setName(request.getName().trim());
        item.setDescription(request.getDescription());
        item.setImage(request.getImage());
        item.setRate(request.getRate());
        item.setEstimatedDuration(request.getEstimatedDuration());
        if (request.getIsActive() != null) item.setIsActive(request.getIsActive());
        if (request.getSortOrder() != null) item.setSortOrder(request.getSortOrder());
        item.setUpdatedAt(ManilaTime.now());
        return ServiceProviderMapper.toPackageDto(packageRepo.save(item));
    }

    @DeleteMapping("/{id}/packages/{packageId}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePackage(@PathVariable Long id, @PathVariable Long packageId) {
        ServiceProvider provider = getOwnedProvider(id);
        packageRepo.delete(packageRepo.findByIdAndProviderId(packageId, provider.getId()).orElseThrow());
    }

    @PutMapping("/{id}/packages/{packageId}/active")
    @Transactional
    public ServicePackageDTO setActive(@PathVariable Long id, @PathVariable Long packageId,
                                       @RequestBody(required = false) java.util.Map<String, Boolean> body) {
        ServiceProvider provider = getOwnedProvider(id);
        Boolean active = body != null ? body.get("isActive") : null;
        if (active == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "isActive is required");
        }
        ServicePackage item = packageRepo.findByIdAndProviderId(packageId, provider.getId()).orElseThrow();
        item.setIsActive(active);
        item.setUpdatedAt(ManilaTime.now());
        return ServiceProviderMapper.toPackageDto(packageRepo.save(item));
    }

    private ServiceProvider getOwnedProvider(Long id) {
        ServiceProvider provider = providerRepo.findById(id).orElseThrow();
        if (!provider.getOwner().getId().equals(currentUser.requireNonAdmin().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can manage this profile");
        }
        return provider;
    }

    private boolean canManageHiddenProfile(Long ownerId) {
        User viewer = currentUser.getOrNull();
        return viewer != null && (viewer.getRole() == Role.ADMIN || viewer.getId().equals(ownerId));
    }

    private static ServicePackage newPackage(ServiceProvider provider, ServicePackageRequest request) {
        UploadUrl.requireUploadUrl(request.getImage(), false);
        return ServicePackage.builder()
                .provider(provider)
                .name(request.getName().trim())
                .description(request.getDescription())
                .image(request.getImage())
                .rate(request.getRate())
                .estimatedDuration(request.getEstimatedDuration())
                .isActive(request.getIsActive() != null ? request.getIsActive() : true)
                .sortOrder(request.getSortOrder() != null ? request.getSortOrder() : 0)
                .build();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
