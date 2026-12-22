package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.ServiceCategory;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Builder(toBuilder = true)
public class ServiceProviderDTO {
    private Long id;
    private Long ownerId;
    private String name;
    private String bio;
    private String thumbnailImage;
    private ServiceCategory category;
    private String barangay;
    private String city;
    private Boolean isAvailable;
    private Boolean isVerified;
    private Boolean isActive;
    private Double ratingAverage;
    private Integer ratingCount;
    private String responseTimeEstimate;
    private Double startingRate;
    private Integer gigPostCost;
    // Percent the client pays on top of the rate, shown before booking.
    private Integer serviceFeePercent;
    // Base pin: set only for the owner (toOwnerDto); null in public responses.
    private Double lat;
    private Double lng;
    // Straight-line km from the caller's home pin; the pin itself is never sent.
    private Double distanceKm;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<ServicePackageDTO> packages;
}
