package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.BusinessKind;

public record FavoriteDTO(BusinessKind kind, Long id, String name, String image, String area, Double ratingAverage, Integer ratingCount) {}
