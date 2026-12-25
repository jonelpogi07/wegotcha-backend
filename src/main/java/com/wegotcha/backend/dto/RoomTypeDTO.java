package com.wegotcha.backend.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.util.List;

@Getter
@Builder(toBuilder = true)
public class RoomTypeDTO {
    private Long id;
    private String name;
    private String description;
    private List<String> photos;
    private Double pricePerNight;
    private Integer maxGuests;
    private Integer unitCount;
    private Boolean isActive;
    /** Null unless the caller supplied dates. */
    private Integer freeUnits;
    /** Nights with no unit left; only on the detail page, null elsewhere. */
    private List<LocalDate> bookedNights;
}
