package com.wegotcha.backend.dto;

/** Hours are for hourly gigs only. Older apps send no body at all. */
public record CompleteGigRequest(Double hours) {}
