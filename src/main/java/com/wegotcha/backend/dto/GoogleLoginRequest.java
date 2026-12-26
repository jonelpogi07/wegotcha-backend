package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Only idToken on the first try; the rest once the server has asked for it. */
public record GoogleLoginRequest(@NotBlank @Size(max = 5000) String idToken,
                                 @Size(max = 50) String firstName,
                                 @Size(max = 50) String lastName,
                                 Boolean adult,
                                 @Size(max = 32) String acceptedTermsVersion,
                                 @Size(max = 20) String emailCode) {}
