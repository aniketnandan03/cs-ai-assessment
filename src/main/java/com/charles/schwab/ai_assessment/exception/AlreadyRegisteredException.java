package com.charles.schwab.ai_assessment.exception;

import com.charles.schwab.ai_assessment.model.RegistrationStatus;
import org.springframework.http.HttpStatus;

/**
 * CS-0101: user is already enrolled or already on the waiting list.
 */
public class AlreadyRegisteredException extends BusinessException {

    public static final String CODE = "CS-0101";

    public AlreadyRegisteredException(RegistrationStatus existingStatus) {
        super(CODE,
                existingStatus == RegistrationStatus.ENROLLED
                        ? "User is already enrolled"
                        : "User is already in waiting list",
                HttpStatus.CONFLICT);
    }
}
