package com.charles.schwab.ai_assessment.model;

import jakarta.validation.constraints.NotBlank;

public record RegistrationRequest(@NotBlank(message = "userId must not be blank") String userId) {
}
