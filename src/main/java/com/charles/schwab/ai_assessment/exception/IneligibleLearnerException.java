package com.charles.schwab.ai_assessment.exception;

import org.springframework.http.HttpStatus;

/**
 * CS-0201: learner is not allowed to be moved into ENROLLED.
 */
public class IneligibleLearnerException extends BusinessException {

    public static final String CODE = "CS-0201";

    public IneligibleLearnerException() {
        super(CODE, "Learner is ineligible for promotion. Contact Administrator.", HttpStatus.UNPROCESSABLE_ENTITY);
    }
}
