package com.charles.schwab.ai_assessment.controller;

import com.charles.schwab.ai_assessment.config.RegistrationProperties;
import com.charles.schwab.ai_assessment.exception.GlobalExceptionHandler;
import com.charles.schwab.ai_assessment.service.ConfiguredEligibilityPolicy;
import com.charles.schwab.ai_assessment.service.ConfiguredEligibilityPolicy;
import com.charles.schwab.ai_assessment.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RegistrationControllerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = buildMockMvc(1, 1);
    }

    private static MockMvc buildMockMvc(int enrollMax, int waitlistMax) {
        RegistrationProperties properties = new RegistrationProperties(
                new RegistrationProperties.Capacity(enrollMax),
                new RegistrationProperties.Capacity(waitlistMax),
                java.util.List.of("LEARNER-101", "LEARNER-202"));
        RegistrationService service = new RegistrationService(properties, new ConfiguredEligibilityPolicy(properties));
        return MockMvcBuilders.standaloneSetup(new RegistrationController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void ineligibleLearnerDirectRequestReturns422() throws Exception {
        register("{\"userId\":\"LEARNER-101\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CS-0201"))
                .andExpect(jsonPath("$.message").value("Learner is ineligible for promotion. Contact Administrator."));
    }

    @Test
    void promotionSkipsIneligibleLearnerAndReportsNewEnrollFailure() throws Exception {
        mockMvc = buildMockMvc(1, 3);
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"LEARNER-101\"}");
        register("{\"userId\":\"b\"}");

        mockMvc.perform(delete("/api/registrations/enrolled/a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$['new-enroll']").value("b"))
                .andExpect(jsonPath("$['new-enroll-failure'][0]").value("LEARNER-101"))
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    void onlyIneligibleLearnerWaitingReturnsSuccessWithFailureAndNoNewEnroll() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"LEARNER-202\"}");

        mockMvc.perform(delete("/api/registrations/enrolled/a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$['new-enroll']").doesNotExist())
                .andExpect(jsonPath("$['new-enroll-failure'][0]").value("LEARNER-202"));
    }

    @Test
    void successWithoutIneligibleLearnersOmitsNewEnrollFailure() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"b\"}");
        mockMvc.perform(delete("/api/registrations/enrolled/a"))
                .andExpect(jsonPath("$['new-enroll']").value("b"))
                .andExpect(jsonPath("$['new-enroll-failure']").doesNotExist());
    }

    private org.springframework.test.web.servlet.ResultActions register(String body) throws Exception {
        return mockMvc.perform(post("/api/registrations")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void enrolledReturns201() throws Exception {
        register("{\"userId\":\"a\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value("a"))
                .andExpect(jsonPath("$.status").value("ENROLLED"));
    }

    @Test
    void waitlistedReturns202() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"b\"}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("WAITLISTED"));
    }

    @Test
    void duplicateReturnsCs0101() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"a\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CS-0101"))
                .andExpect(jsonPath("$.message").value("User is already enrolled"));
    }

    @Test
    void fullReturnsCs1011() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"b\"}");
        register("{\"userId\":\"c\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CS-1011"))
                .andExpect(jsonPath("$.message").value("Too many people are waiting, try after sometime."));
    }

    @Test
    void removeEnrolledPromotesWaitlistedUser() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"b\"}");
        mockMvc.perform(delete("/api/registrations/enrolled/a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$['new-enroll']").value("b"))
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    void removeEnrolledWithoutWaitlistOmitsNewEnroll() throws Exception {
        register("{\"userId\":\"a\"}");
        mockMvc.perform(delete("/api/registrations/enrolled/a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$['new-enroll']").doesNotExist())
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    void removeEnrolledUnknownUserReturns404() throws Exception {
        mockMvc.perform(delete("/api/registrations/enrolled/ghost"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("failure"))
                .andExpect(jsonPath("$.reason").value("User is not enrolled"))
                .andExpect(jsonPath("$['new-enroll']").doesNotExist());
    }

    @Test
    void removeWaitlistedReturnsSuccess() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"b\"}");
        mockMvc.perform(delete("/api/registrations/waitlist/b"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$['new-enroll']").doesNotExist());
    }

    @Test
    void removeWaitlistedForEnrolledUserReturns404() throws Exception {
        register("{\"userId\":\"a\"}");
        mockMvc.perform(delete("/api/registrations/waitlist/a"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("failure"))
                .andExpect(jsonPath("$.reason").value("User is not in waiting list"));
    }

    @Test
    void repeatedDropReturns404ThenLeavesStateUntouched() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\"b\"}");
        mockMvc.perform(delete("/api/registrations/enrolled/a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['new-enroll']").value("b"));
        mockMvc.perform(delete("/api/registrations/enrolled/a"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("failure"))
                .andExpect(jsonPath("$.reason").value("User is not enrolled"));
        // b is enrolled now, so the waitlist drop for b fails
        mockMvc.perform(delete("/api/registrations/waitlist/b"))
                .andExpect(status().isNotFound());
    }

    @Test
    void missingUserIdFieldReturns400() throws Exception {
        register("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CS-0001"));
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        register("{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CS-0001"))
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));
    }

    @Test
    void missingBodyReturns400() throws Exception {
        mockMvc.perform(post("/api/registrations").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CS-0001"));
    }

    @Test
    void userIdIsTrimmedSoPaddedDuplicateIsRejected() throws Exception {
        register("{\"userId\":\"a\"}");
        register("{\"userId\":\" a \"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CS-0101"));
    }

    @Test
    void blankUserIdReturns400() throws Exception {
        register("{\"userId\":\"  \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CS-0001"));
    }
}
