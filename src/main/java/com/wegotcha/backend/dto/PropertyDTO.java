package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.PropertyType;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalTime;
import java.util.List;

@Getter
@Builder(toBuilder = true)
public class PropertyDTO {
    private Long id;
    private Long ownerId;
    private String ownerName;
    private String name;
    private PropertyType type;
    private String description;
    private String thumbnailImage;
    private List<String> photos;
    private String barangay;
    private String city;
    private Double lat;
    private Double lng;
    private LocalTime checkInTime;
    private LocalTime checkOutTime;
    private Boolean isVerified;
    private Boolean isActive;
    private Double ratingAverage;
    private Integer ratingCount;
    /** Cheapest active room price per night; null when no active room. */
    private Double fromPrice;
    /** Service fee percent the guest pays on top of the stay total (default 10). */
    private Integer completionFeePercent;
    private Integer downpaymentPercent;
    private List<RoomTypeDTO> rooms;
}
