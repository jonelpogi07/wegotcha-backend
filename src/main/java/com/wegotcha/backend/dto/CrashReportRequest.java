package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Longer texts are cut by the service, but nothing far past them is accepted. */
public record CrashReportRequest(@NotBlank @Pattern(regexp = "APP|WEB") String source, @Size(max = 60) String version,
                                 @Size(max = 1000) String place, @NotBlank @Size(max = 5000) String message, @Size(max = 20000) String stack) {}
