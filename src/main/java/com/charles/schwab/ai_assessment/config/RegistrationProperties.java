package com.charles.schwab.ai_assessment.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Externalized registration settings ({@code registration.*} in application.yml).
 *
 * @param enroll            maximum number of enrolled learners
 * @param waitlist          maximum number of waitlisted learners
 * @param ineligibleLearners learner IDs that must never be enrolled or promoted
 */
@Validated
@ConfigurationProperties(prefix = "registration")
public record RegistrationProperties(
        @Valid @NotNull Capacity enroll,
        @Valid @NotNull Capacity waitlist,
        List<String> ineligibleLearners) {

    public RegistrationProperties {
        ineligibleLearners = ineligibleLearners == null ? List.of() : List.copyOf(ineligibleLearners);
    }

    public record Capacity(@Min(1) int maxCount) {
    }
}
