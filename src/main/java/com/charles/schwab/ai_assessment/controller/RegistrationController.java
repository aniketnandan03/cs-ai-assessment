package com.charles.schwab.ai_assessment.controller;

import com.charles.schwab.ai_assessment.model.RegistrationRequest;
import com.charles.schwab.ai_assessment.model.RegistrationResponse;
import com.charles.schwab.ai_assessment.model.RegistrationStatus;
import com.charles.schwab.ai_assessment.model.RemovalResponse;
import com.charles.schwab.ai_assessment.service.RegistrationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/registrations")
public class RegistrationController {

    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    /** 201 Created when enrolled, 202 Accepted when waitlisted. */
    @PostMapping
    public ResponseEntity<RegistrationResponse> register(@Valid @RequestBody RegistrationRequest request) {
        String userId = request.userId().trim();
        RegistrationStatus status = registrationService.register(userId);
        HttpStatus http = status == RegistrationStatus.ENROLLED ? HttpStatus.CREATED : HttpStatus.ACCEPTED;
        return ResponseEntity.status(http).body(new RegistrationResponse(userId, status));
    }

    /** Removes an enrolled user and promotes the next waitlisted user, if any. */
    @DeleteMapping("/enrolled/{userId}")
    public ResponseEntity<RemovalResponse> removeEnrolled(@PathVariable String userId) {
        return toResponse(registrationService.removeEnrolled(userId.trim()));
    }

    /** Removes a waitlisted user. */
    @DeleteMapping("/waitlist/{userId}")
    public ResponseEntity<RemovalResponse> removeWaitlisted(@PathVariable String userId) {
        return toResponse(registrationService.removeWaitlisted(userId.trim()));
    }

    private ResponseEntity<RemovalResponse> toResponse(RemovalResponse result) {
        return ResponseEntity.status(result.isSuccess() ? HttpStatus.OK : HttpStatus.NOT_FOUND).body(result);
    }
}
