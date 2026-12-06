package com.charles.schwab.ai_assessment.service;

import com.charles.schwab.ai_assessment.config.RegistrationProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConfiguredEligibilityPolicyTest {

    private static ConfiguredEligibilityPolicy policy(List<String> ineligible) {
        return new ConfiguredEligibilityPolicy(new RegistrationProperties(
                new RegistrationProperties.Capacity(10),
                new RegistrationProperties.Capacity(15),
                ineligible));
    }

    @Test
    void configuredIdsAreIneligible() {
        ConfiguredEligibilityPolicy policy = policy(List.of("LEARNER-101", "LEARNER-202"));
        assertThat(policy.isEligible("LEARNER-101")).isFalse();
        assertThat(policy.isEligible("LEARNER-202")).isFalse();
    }

    @Test
    void otherIdsAreEligible() {
        ConfiguredEligibilityPolicy policy = policy(List.of("LEARNER-101", "LEARNER-202"));
        assertThat(policy.isEligible("LEARNER-303")).isTrue();
        assertThat(policy.isEligible("LEARNER-1011")).isTrue();
    }

    @Test
    void matchingIgnoresCaseAndSurroundingWhitespace() {
        ConfiguredEligibilityPolicy policy = policy(List.of("LEARNER-101"));
        assertThat(policy.isEligible("learner-101")).isFalse();
        assertThat(policy.isEligible(" LEARNER-101 ")).isFalse();
    }

    @Test
    void emptyOrMissingListMakesEveryoneEligible() {
        assertThat(policy(List.of()).isEligible("LEARNER-101")).isTrue();
        assertThat(policy(null).isEligible("LEARNER-101")).isTrue();
    }
}
