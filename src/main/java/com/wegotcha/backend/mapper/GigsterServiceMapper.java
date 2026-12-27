package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.GigsterService;
import com.wegotcha.backend.dto.GigsterServiceDTO;

import java.util.List;
import java.util.Objects;

public final class GigsterServiceMapper {
    private GigsterServiceMapper() {}

    /** Distinct skill names across the given services; the source of every user's derived skills. */
    public static List<String> skillNames(List<GigsterService> services) {
        return services.stream()
                .map(GigsterService::getSkill)
                .filter(Objects::nonNull)
                .distinct()
                .map(Enum::name)
                .toList();
    }

    public static GigsterServiceDTO toDto(GigsterService service) {
        return GigsterServiceDTO.builder()
                .id(service.getId())
                .gigsterId(service.getOwner().getId())
                .name(service.getName())
                .skill(service.getSkill())
                .description(service.getDescription())
                .image(service.getImage())
                .photos(service.getPhotos() == null ? List.of() : service.getPhotos())
                .rate(service.getRate())
                .estimatedDuration(service.getEstimatedDuration())
                .isActive(service.getIsActive())
                .sortOrder(service.getSortOrder())
                .build();
    }
}
