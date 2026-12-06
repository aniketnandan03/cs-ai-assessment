package com.charles.schwab.ai_assessment.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Response of the removal endpoints. Null fields ({@code reason}, {@code new-enroll},
 * {@code new-enroll-failure}) are omitted from the JSON.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RemovalResponse(
        String status,
        String reason,
        @JsonProperty("new-enroll") String newEnroll,
        @JsonProperty("new-enroll-failure") List<String> newEnrollFailure) {

    public static final String SUCCESS = "success";
    public static final String FAILURE = "failure";

    public static RemovalResponse success(String newEnroll) {
        return success(newEnroll, List.of());
    }

    /**
     * @param newEnroll  the learner promoted from the waitlist, or null
     * @param failedIds  waitlisted learners that were skipped because they are ineligible (omitted when empty)
     */
    public static RemovalResponse success(String newEnroll, List<String> failedIds) {
        return new RemovalResponse(SUCCESS, null, newEnroll, failedIds.isEmpty() ? null : List.copyOf(failedIds));
    }

    public static RemovalResponse failure(String reason) {
        return new RemovalResponse(FAILURE, reason, null, null);
    }

    @JsonIgnore
    public boolean isSuccess() {
        return SUCCESS.equals(status);
    }
}
