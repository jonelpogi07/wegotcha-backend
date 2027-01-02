package com.wegotcha.backend.dto;

/** One thing a person still has open. Started work stays open when they are suspended; the rest is cancelled. */
public record OpenWorkDTO(String kind, Long id, String title, String role, boolean started) {}
