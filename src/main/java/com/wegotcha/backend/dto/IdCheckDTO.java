package com.wegotcha.backend.dto;

/** What the person sees about their own ID check. status is NONE before they send anything. */
public record IdCheckDTO(String status, String reason) {}
