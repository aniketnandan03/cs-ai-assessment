# AI Usage Record (Acceptance Criterion 7)

AI assistant: Cursor agent. Activities: requirements analysis, design clarification, implementation, test authoring, design documentation.
Verification for every step: `.\mvnw.cmd test` (JUnit 5 / AssertJ / MockMvc), result noted per step.

## Step 1: Plan the user-enlisting feature

**Prompt:** "Understand the DESIGN.md first. We need to plan to implement the basic functionality of the user enlisting procedure. Plan the develop and take approval."

**AI response (summary):** Proposed a layered plan (config, model, `RegistrationService` with a single `ReentrantLock`, controller, error handler, tests) and asked about duplicate handling, "full" error handling and success status codes because `DESIGN.md` did not specify them.

**Decision:** Edited. The user replaced the AI's generic options with business error codes: `CS-0101` for duplicates (messages "User is already enrolled" / "User is already in waiting list"), `CS-1011` "Too many people are waiting, try after sometime." for full. The AI's suggested `201`/`202` success codes were accepted. The AI's `409` HTTP status for both errors and the invented validation code `CS-0001` were accepted without objection.

**Verification:** 5 service tests + 5 controller tests + context load; build green. Concurrency test: 50 threads gave exactly 10 enrolled, 15 waitlisted, 25 rejected.

## Step 2: Removal endpoints and waitlist promotion

**Prompt:** "The controller for the removal of the enrolled/waitlisted is not present even though it is mentioned in the design.md. ... Removal of enroll request should be validated (marked ENROLLED and actually present in the enroll set) ... take poll from the waitlist and add in the enlisted ... response JSON {status, reason, new-enroll} ... statusCache should be updated by locking. Understand the requirement and ask if question. Update the info in DESIGN.md as well."

**AI response (summary):** Restated the requirement, asked about endpoint shape, failure HTTP status, `reason` content, `new-enroll` when nobody is promoted, and whether to align the register error format. Implemented `DELETE /api/registrations/enrolled/{userId}` and `/waitlist/{userId}`, atomic remove-and-promote under the lock, `RemovalResponse` with null fields omitted, and rewrote `DESIGN.md`.

**Decision:** Accepted. The user picked the AI's recommended options (path-variable endpoints, `404` on failure, plain-text reason, omit `new-enroll`, keep register error format). The user's own requirement text (validation in both cache and set, cache update under lock) was implemented as stated.

**Verification:** 23 tests passing, including FIFO promotion, promoted user's cache status (a re-register returns `CS-0101`), and 10 concurrent drops promoting `u11` to `u20` exactly once each.

## Step 3: Acceptance-criteria gap analysis and extra coverage

**Prompt:** "Understand the ACCEPTANCE CRITERIA from DESIGN.md and analyse the code gap. Add the test coverage for the remaining tasks."

**AI response (summary):** Found these gaps against the criteria:
1. No prerequisite/eligibility rule existed (criteria 1, 3, 4, 6 depend on it) and it is not defined anywhere in the design.
2. Malformed or missing JSON bodies returned the framework default error instead of a clear result (criterion 5).
3. Missing tests for repeated drops, duplicate waitlist records, state integrity after failed drops, concurrent duplicates, and concurrent register + drop mixes (criteria 2, 5, 6).
4. No AI usage record (criterion 7).

The AI implemented items 2 and 3 immediately (new `GlobalExceptionHandler` branch, `enrolledCount()` / `waitlistSize()` read accessors for tests) and asked the user to define the prerequisite.

**Decision on the AI's suggestions:** The AI offered three ways to source the prerequisite (request flag, request course list, config set) and a "reject at registration" default. The user **rejected** those options and defined their own design: an interface plus a fixed configured list (`LEARNER-101`, `LEARNER-202`), the exact rejection message "Learner is ineligible for promotion. Contact Administrator.", and a `new-enroll-failure` key for skipped promotion candidates. That design was implemented as given.

**AI assumptions made while implementing the user's design (to be confirmed by the user):**
* Business code `CS-0201` with HTTP `422` for the direct-request rejection (user gave only the message).
* The eligibility check runs only when a learner is about to enter ENROLLED; an ineligible learner who registers while enrollment is full is waitlisted.
* A skipped ineligible learner is removed from the waitlist and has its status cleared (not retained).
* `new-enroll-failure` is a JSON array, because several ineligible learners can be skipped in one promotion.
* ID matching is case-insensitive and whitespace-trimmed.

**Verification:** `.\mvnw.cmd test` reports 55 tests, 0 failures: eligibility policy unit tests, service tests (direct rejection, skip-and-promote, consecutive ineligible, none eligible, no stale status, concurrent drops with ineligible learners), controller tests for the `422` body and the `new-enroll-failure` JSON, and a Spring context test confirming `application.yml` binds the ineligible list.
