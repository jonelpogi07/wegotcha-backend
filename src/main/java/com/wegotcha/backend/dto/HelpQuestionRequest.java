package com.wegotcha.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record HelpQuestionRequest(@NotBlank @Size(max = 500) String question) {}
