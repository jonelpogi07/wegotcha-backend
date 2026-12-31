package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.BusinessKind;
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
        return providerRepo.findWithPackagesById(providerRepo.findByOwnerId(ownerId)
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
        if (providerRepo.findByOwnerId(owner.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a service provider profile");
        }
        GeoUtil.requireValidPin(request.getLat(), request.getLng(), false);
        UploadUrl.requireUploadUrl(request.getThumbnailImage(), false);
        ServiceProvider provider = ServiceProvider.builder()
                .owner(owner)
                .name(request.getName().trim())
                .bio(request.getBio())
                .thumbnailImage(request.getThumbnailImage())
                .category(request.getCategory())
                .barangay(request.getBarangay().trim())
                .city(request.getCity().trim())
                .isAvailable(request.getIsAvailable() != null ? request.getIsAvailable() : true)
                .responseTimeEstimate(request.getResponseTimeEstimate())
                .startingRate(request.getStartingRate() != null ? request.getStartingRate() : 350.0)
                .lat(request.getLat())
                .lng(request.getLng())
                .build();
        providerRepo.save(provider);
        return ServiceProviderMapper.toDto(provider, true);
    }

    @PutMapping("/{id}")
    @Transactional
    public ServiceProviderDTO update(@PathVariable Long id, @Valid @RequestBody UpdateServiceProviderRequest request) {
        ServiceProvider provider = getOwnedProvider(id);
        GeoUtil.requireValidPin(request.getLat(), request.getLng(), false);
        UploadUrl.requireUploadUrl(request.getThumbnailImage(), false);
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
        return ServiceProviderMapper.toDto(providerRepo.save(provider), true);
    }

    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        providerRepo.delete(getOwnedProvider(id));
        staff.forget(BusinessKind.SERVICE, id);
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
