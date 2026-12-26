package com.wegotcha.backend.dto;

import com.wegotcha.backend.service.GoogleLoginService;

/** auth is set only when the status is SIGNED_IN. */
public record GoogleLoginResponse(GoogleLoginService.Status status, AuthResponse auth, String email, String firstName, String lastName) {}
