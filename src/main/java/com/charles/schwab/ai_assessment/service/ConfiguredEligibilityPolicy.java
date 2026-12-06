package com.charles.schwab.ai_assessment.service;

import com.charles.schwab.ai_assessment.config.RegistrationProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Eligibility policy backed by the {@code registration.ineligible-learners} configuration.
 * Matching is case-insensitive so a differently-cased ID cannot bypass the block.
 */
@Component
public class ConfiguredEligibilityPolicy implements EligibilityPolicy {

    private final Set<String> ineligible;

    public ConfiguredEligibilityPolicy(RegistrationProperties properties) {
        this.ineligible = properties.ineligibleLearners().stream()
                .map(ConfiguredEligibilityPolicy::normalize)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean isEligible(String learnerId) {
        return learnerId == null || !ineligible.contains(normalize(learnerId));
    }

    private static String normalize(String id) {
        return id.trim().toUpperCase(Locale.ROOT);
    }
}
