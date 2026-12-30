package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.SavedKind;

/** amount is for a gig; open is false when a saved gig was taken, closed or its time passed. */
public record FavoriteDTO(SavedKind kind, Long id, String name, String image, String area, Double ratingAverage, Integer ratingCount, Double amount, boolean open) {}
