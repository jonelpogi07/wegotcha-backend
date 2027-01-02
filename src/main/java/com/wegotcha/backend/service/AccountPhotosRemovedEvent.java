package com.wegotcha.backend.service;

/** A deleted account's photos are off its gigs and reviews; the files can go. */
public record AccountPhotosRemovedEvent(Long userId) {}
