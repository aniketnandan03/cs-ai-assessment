package com.charles.schwab.ai_assessment.service;

/**
 * Decides whether a learner may be moved into the ENROLLED state, either by a direct
 * registration request or by promotion from the waitlist.
 */
public interface EligibilityPolicy {

    boolean isEligible(String learnerId);
}
