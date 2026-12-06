# Technical Design Specification (`DESIGN.md`)

## 1. Overview & Architecture
This service is a Spring Boot backend application managing course/event registration with fixed capacity constraints, automatic FIFO waitlist promotion, and thread-safe state transitions. All state is maintained in-memory within a singleton Spring service bean.

### System Flow
1. **REST Controller Layer (`RegistrationController`):** Exposes three HTTP endpoints for user registration, removal of enrolled users, and removal of waitlisted users.
2. **Service Layer (`RegistrationService`):** Encapsulates business logic, concurrency control (`ReentrantLock`), capacity enforcement, and atomic state synchronization across data structures.
3. **In-Memory State Store:**
   * **Enrolled Store:** `HashSet<String>` holding active enrolled user IDs.
   * **Waitlist Store:** `ArrayBlockingQueue<String>` maintaining FIFO ordering of waitlisted user IDs with a bounded capacity.
   * **Status Lookup Cache:** Application-scoped `Map<String, String>` (backed by `ConcurrentHashMap<String, String>`) mapping `userId` to serialized `RegistrationStatus` enum values (`ENROLLED`, `WAITLISTED`). A user who is removed has no entry in the cache.

**Invariant:** every mutation of the three stores happens while holding the single service lock, so the stores never disagree with each other.

---

## 2. Configuration (`application.yml`)
Maximum capacities are externalized and bound via `@ConfigurationProperties` (`RegistrationProperties`, validated, minimum 1):

```yaml
registration:
  enroll:
    max-count: 10
  waitlist:
    max-count: 15
  ineligible-learners:
    - LEARNER-101
    - LEARNER-202
```

`ineligible-learners` is the fixed list of learner IDs that fail the eligibility ("prerequisite") rule, see section 3.5. It is optional; when absent everyone is eligible.

---

## 3. REST API

### 3.1 Register a user
`POST /api/registrations`

Request:
```json
{ "userId": "u1" }
```

| Case | HTTP | Body |
|---|---|---|
| Enrolled (fewer than `enroll.max-count` enrolled) | `201 Created` | `{"userId":"u1","status":"ENROLLED"}` |
| Waitlisted (enrollment full, waitlist has room) | `202 Accepted` | `{"userId":"u1","status":"WAITLISTED"}` |
| User already enrolled | `409 Conflict` | `{"code":"CS-0101","message":"User is already enrolled"}` |
| User already in waiting list | `409 Conflict` | `{"code":"CS-0101","message":"User is already in waiting list"}` |
| Enrollment and waitlist full | `409 Conflict` | `{"code":"CS-1011","message":"Too many people are waiting, try after sometime."}` |
| Seat is free but the learner is ineligible (section 3.5) | `422 Unprocessable Entity` | `{"code":"CS-0201","message":"Learner is ineligible for promotion. Contact Administrator."}` |
| Blank or missing `userId` | `400 Bad Request` | `{"code":"CS-0001","message":"userId must not be blank"}` |
| Missing or malformed JSON body | `400 Bad Request` | `{"code":"CS-0001","message":"Request body is missing or malformed"}` |

### 3.2 Remove an enrolled user (with waitlist promotion)
`DELETE /api/registrations/enrolled/{userId}`

Processing (all inside one lock):
1. **Validate:** the `statusCache` entry for `userId` must be `ENROLLED` **and** `userId` must actually be present in the enrolled set. Otherwise the request fails.
2. **Remove** `userId` from the enrolled set and delete its `statusCache` entry.
3. **Promote:** `poll()` the head of the waitlist queue and check it against the eligibility policy (section 3.5), repeating until a learner is promoted or the queue is empty:
   * **Eligible:** add it to the enrolled set and update its `statusCache` entry from `WAITLISTED` to `ENROLLED` (still under the same lock). This is the `new-enroll` learner.
   * **Ineligible:** the learner is rejected from promotion. It stays removed from the queue, its `statusCache` entry is deleted, and its ID is collected into `new-enroll-failure`. The next waitlisted learner is tried.
4. Respond with the removal result, including the promoted ID in `new-enroll` and any skipped IDs in `new-enroll-failure`.

### 3.3 Remove a waitlisted user
`DELETE /api/registrations/waitlist/{userId}`

Processing (all inside one lock):
1. **Validate:** the `statusCache` entry for `userId` must be `WAITLISTED` **and** `userId` must actually be present in the waitlist queue. Otherwise the request fails.
2. **Remove** `userId` from the queue and delete its `statusCache` entry.
3. No promotion happens, because no enrollment seat was freed.

### 3.4 Removal response format
Both removal endpoints return JSON:

```json
{
  "status": "success | failure",
  "reason": "<present only when status is failure>",
  "new-enroll": "<present only when a waitlisted user was promoted>",
  "new-enroll-failure": ["<IDs of waitlisted learners skipped because they are ineligible; present only when there were any>"]
}
```

| Case | HTTP | Body |
|---|---|---|
| Enrolled user removed, waitlist user promoted | `200 OK` | `{"status":"success","new-enroll":"u11"}` |
| Enrolled user removed, waitlist empty | `200 OK` | `{"status":"success"}` |
| Enrolled user removed, head of waitlist ineligible, next learner promoted | `200 OK` | `{"status":"success","new-enroll":"u12","new-enroll-failure":["LEARNER-101"]}` |
| Enrolled user removed, only ineligible learners waiting (seat stays free) | `200 OK` | `{"status":"success","new-enroll-failure":["LEARNER-101"]}` |
| Waitlisted user removed | `200 OK` | `{"status":"success"}` |
| User is not enrolled (unknown, waitlisted, or inconsistent state) | `404 Not Found` | `{"status":"failure","reason":"User is not enrolled"}` |
| User is not in the waiting list | `404 Not Found` | `{"status":"failure","reason":"User is not in waiting list"}` |

Fields that do not apply are omitted from the JSON (not returned as `null`). The register endpoint keeps its own `{code, message}` error format (section 3.1).

### 3.5 Eligibility policy (the "prerequisite" rule)
The eligibility rule is abstracted behind the interface `EligibilityPolicy { boolean isEligible(String learnerId); }`. The default implementation, `ConfiguredEligibilityPolicy`, treats every ID in `registration.ineligible-learners` as ineligible (`LEARNER-101` and `LEARNER-202`). Matching ignores case and surrounding whitespace.

The policy is evaluated at the moment a learner is about to be added to the **enrolled** set, under the service lock:

| Moment | Ineligible learner outcome |
|---|---|
| Direct `POST` while a seat is free | Rejected with `422` / `CS-0201`. Not enrolled, not waitlisted, no record kept. |
| Direct `POST` while enrollment is full | Waitlisted as usual (the check is only made when entering ENROLLED). |
| Promotion from the waitlist | Skipped and **removed from the waitlist** (status cleared), reported in `new-enroll-failure`. The next learner in FIFO order is promoted instead. |

Consistent policy: an ineligible learner is never enrolled or promoted, and a skipped learner is not retained in the queue; they must contact an administrator (and may register again, which is again subject to the rule). If no eligible learner is waiting, the dropped seat simply stays free and the removal still succeeds.

---

## 4. Concurrency
* A single `ReentrantLock` guards all reads and writes of the enrolled set, the waitlist and the status cache (`lock()` / `try ... finally unlock()`).
* Removal and promotion form one atomic step, so another thread can never register into the freed seat ahead of the waitlisted user, and the cache entry of the promoted user is updated under the lock.

## 5. Acceptance Criteria
1. Enrollment succeeds when capacity remains and the learner satisfies the stated prerequisite rule.
2. When full, an eligible learner joins the waitlist once; duplicate enrollment requests do not create duplicate
records.
3. Dropping an enrolled learner opens a seat and promotes the earliest eligible waitlisted learner according to
the documented eligibility policy.
4. An ineligible learner is not enrolled or promoted. The documented policy for skipping or retaining that
learner is applied consistently.
5. Invalid requests and duplicate drops return clear results without corrupting enrollment, capacity, or waitlist
state.
6. Tests cover available capacity, full capacity, duplicate requests, FIFO promotion, prerequisite failure, and
invalid or repeated drops. If the starter uses concurrent requests, preserve its transaction or locking pattern
and add a focused concurrency test where practical.
7. Use AI for at least one engineering activity. Record the prompts used, relevant AI response or summary,
whether each suggestion was accepted, edited, or rejected, and how the resulting work was verified.