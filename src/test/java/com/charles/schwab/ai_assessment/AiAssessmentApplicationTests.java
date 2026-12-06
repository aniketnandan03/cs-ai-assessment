package com.charles.schwab.ai_assessment;

import com.charles.schwab.ai_assessment.config.RegistrationProperties;
import com.charles.schwab.ai_assessment.service.EligibilityPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class AiAssessmentApplicationTests {

	@Autowired
	private RegistrationProperties properties;

	@Autowired
	private EligibilityPolicy eligibilityPolicy;

	@Test
	void contextLoads() {
	}

	@Test
	void applicationYmlIsBoundIncludingIneligibleLearners() {
		assertThat(properties.enroll().maxCount()).isEqualTo(10);
		assertThat(properties.waitlist().maxCount()).isEqualTo(15);
		assertThat(properties.ineligibleLearners()).containsExactly("LEARNER-101", "LEARNER-202");
		assertThat(eligibilityPolicy.isEligible("LEARNER-101")).isFalse();
		assertThat(eligibilityPolicy.isEligible("LEARNER-202")).isFalse();
		assertThat(eligibilityPolicy.isEligible("LEARNER-303")).isTrue();
	}

}
