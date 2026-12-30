package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Size;

/** The photo is needed only when a rider reports a closed store. */
public record NotThereRequest(@Size(max = 1000) String photoUrl) {}
