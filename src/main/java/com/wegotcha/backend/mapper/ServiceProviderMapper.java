package com.wegotcha.backend.mapper;

import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.domain.ServicePackage;
import com.wegotcha.backend.domain.ServiceProvider;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.ServicePackageDTO;
import com.wegotcha.backend.dto.ServiceProviderDTO;
import com.wegotcha.backend.service.ServiceFee;

import java.util.Comparator;
import java.util.List;

public final class ServiceProviderMapper {
    private ServiceProviderMapper() {}

    public static ServiceProviderDTO toDto(ServiceProvider provider, boolean includePackages) {
        return toDto(provider, includePackages, null);
    }

    public static ServiceProviderDTO toDto(ServiceProvider provider, boolean includePackages, User viewer) {
        List<ServicePackageDTO> packages = includePackages
                ? provider.getPackages().stream()
                    .sorted(Comparator.comparing(ServicePackage::getSortOrder, Comparator.nullsLast(Integer::compareTo))
                            .thenComparing(ServicePackage::getId))
                    .map(ServiceProviderMapper::toPackageDto)
                    .toList()
                : List.of();
        return ServiceProviderDTO.builder()
                .id(provider.getId())
                .ownerId(provider.getOwner().getId())
                .name(provider.getName())
                .bio(provider.getBio())
                .thumbnailImage(provider.getThumbnailImage())
                .category(provider.getCategory())
                .barangay(provider.getBarangay())
                .city(provider.getCity())
                .isAvailable(provider.getIsAvailable())
                .isVerified(provider.getIsVerified())
                .isActive(provider.getIsActive())
                .ratingAverage(provider.getRatingAverage())
                .ratingCount(provider.getRatingCount())
                .responseTimeEstimate(provider.getResponseTimeEstimate())
                .startingRate(provider.getStartingRate())
                .gigPostCost(provider.getGigPostCost())
                .serviceFeePercent(ServiceFee.percent(provider.getCompletionFeePercent()))
                .createdAt(provider.getCreatedAt())
                .updatedAt(provider.getUpdatedAt())
                .packages(packages)
                .distanceKm(viewer == null ? null
                        : GeoUtil.roundedKm(viewer.getHomeLat(), viewer.getHomeLng(), provider.getLat(), provider.getLng()))
                .build();
    }

    public static ServiceProviderDTO toOwnerDto(ServiceProvider provider) {
        return toDto(provider, true).toBuilder().lat(provider.getLat()).lng(provider.getLng()).build();
    }

    public static ServicePackageDTO toPackageDto(ServicePackage item) {
        return ServicePackageDTO.builder()
                .id(item.getId())
                .providerId(item.getProvider().getId())
                .name(item.getName())
                .description(item.getDescription())
                .image(item.getImage())
                .rate(item.getRate())
                .estimatedDuration(item.getEstimatedDuration())
                .isActive(item.getIsActive())
                .sortOrder(item.getSortOrder())
                .build();
    }
}
