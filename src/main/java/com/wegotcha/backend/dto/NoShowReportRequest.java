package com.wegotcha.backend.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** What the reporter picked and wrote. Older apps send nothing at all. */
public record NoShowReportRequest(@Pattern(regexp = "CANCELLED|NO_SHOW") String kind, @Size(max = 500) String note) {}
