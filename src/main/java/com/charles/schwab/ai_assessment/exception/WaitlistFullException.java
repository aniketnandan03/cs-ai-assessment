package com.charles.schwab.ai_assessment.exception;

import org.springframework.http.HttpStatus;

/**
 * CS-1011: enrollment and waitlist are both at capacity.
 */
public class WaitlistFullException extends BusinessException {

    public static final String CODE = "CS-1011";

    public WaitlistFullException() {
        super(CODE, "Too many people are waiting, try after sometime.", HttpStatus.CONFLICT);
    }
}
