package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.PhotoUpload;

import java.util.List;

/** A saved gig or profile no longer shows {@code removed}. */
public record PhotosReplacedEvent(Long userId, PhotoUpload.Kind kind, List<String> removed) {}
