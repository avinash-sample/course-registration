# Course Waitlist REST API

**Prompt 3 implementation handoff**

Implement the feature from scratch in the empty project repository. Use Java 21 and Spring Boot for a REST API that serves one configured course offering, with all state held in memory in a single JVM. Use the revised design from Prompt 2 for the diagrams and rationale. This handoff captures the behavior, API contract, and checks needed for implementation.

## 1. HTTP contract

Implement these two public endpoints.

| Operation | Endpoint | Input |
| --- | --- | --- |
| Enroll or join the waitlist | `POST /offerings/{offeringId}/enrollments` | JSON object such as `{"learnerId":"L1"}` |
| Drop an enrolled learner | `DELETE /offerings/{offeringId}/enrollments/{learnerId}` | Offering and learner IDs from the path |

Every documented response includes a stable JSON `code` and a readable `message`. Include the additional fields below. Capture values that depend on state, such as queue position and promotion, while holding the lock so they describe the outcome of that request.

| Outcome | HTTP | `code` | Additional response fields |
| --- | --- | --- | --- |
| Eligible learner takes an open seat | 201 | `ENROLLED` | `learnerId`, `status: "ENROLLED"` |
| Eligible learner joins a full offering's waitlist | 201 | `WAITLISTED` | `learnerId`, `status: "WAITLISTED"`, `waitlistPosition` |
| Learner is already enrolled | 200 | `ALREADY_ENROLLED` | `learnerId`, `status: "ENROLLED"` |
| Learner is already waitlisted | 200 | `ALREADY_WAITLISTED` | `learnerId`, `status: "WAITLISTED"`, `waitlistPosition` |
| New request fails the prerequisite | 422 | `PREREQUISITE_NOT_MET` | `learnerId` |
| Enrolled learner drops | 200 | `DROPPED` | `learnerId`, `promotion` |
| Known learner drops without an active enrollment | 409 | `NOT_ENROLLED` | `learnerId` |
| Invalid request shape or ID format | 400 | `INVALID_INPUT` | `details` array |
| Well-formed learner ID is unknown | 404 | `UNKNOWN_LEARNER` | — |
| Well-formed offering ID is unknown | 404 | `UNKNOWN_OFFERING` | — |

`waitlistPosition` is a one-based snapshot. Other operations can change it. A duplicate request preserves the learner's relative queue order. For a successful drop, return `"promotion":{"promoted":true,"learnerId":"L2"}` if someone was promoted or `"promotion":{"promoted":false,"learnerId":null}` if the seat remains vacant.

The enrollment body must be a JSON object with a nonblank string `learnerId`. Handle malformed JSON, non-object bodies, missing or blank IDs, wrong field types, and unknown fields as `INVALID_INPUT`. Apply the design's unknown-ID outcomes after the request is well formed. Invalid requests leave enrollment and the waitlist unchanged.

## 2. Enrollment and drop behavior

1. **Enroll.** Validate the offering and learner. Return the existing enrolled or waitlisted status before checking prerequisites for a new request. That preserves the result even if a queued learner's eligibility has changed since joining. A new request must satisfy the offering's prerequisite. Enroll the learner if there is a seat or append them once to the FIFO queue if the offering is full.
2. **Drop.** Validate the offering and learner. Return `NOT_ENROLLED` if the learner has no active enrollment, including when they are only waitlisted or have already dropped. Preserve the waitlist in both cases.
3. **Promote.** Only a successful drop triggers promotion. Remove the enrolled learner and scan the queue from the front. Remove each entry found ineligible during the scan and continue until the first eligible learner is promoted or the queue is empty. Remove each dequeued learner from the queue membership set. If nobody qualifies, leave the seat open. A learner removed as ineligible can make a new request after regaining eligibility.

## 3. State and concurrency

- Model one offering with a fixed ID, capacity, and prerequisite ID. Keep an enrolled set, a FIFO deque, and a queue membership set. Keep a learner registry with known IDs and completed prerequisites.
- Use one offering lock for checks that depend on state and for mutations. Keep the deque and membership set in sync under that lock. A successful drop holds the lock continuously from releasing the seat through the entire promotion scan and result.
- Define FIFO order by the order eligible learners are appended under the lock. Overlapping HTTP requests may acquire the lock in a different order from network arrival.
- After each completed operation, enrollment is within capacity, each learner appears at most once in each collection, enrolled and waitlisted learners are disjoint, and a nonempty waitlist implies the offering is full.
- Keep eligibility changes available through the test fixture under the same lock. Keep the public API to the two documented endpoints. Run the service in one JVM. State resets when the application restarts.

## 4. Implementation and smoke check

1. Set up a minimal Spring Boot build for Java 21 in the empty repository.
2. Implement the offering state and service behavior with a single lock. Add the REST controller and error mapping for the documented responses.
3. Seed an initially empty offering and enough known demo learners to exercise available capacity, a full offering, promotion, and prerequisite failure. Use a fresh state instance for each isolated test.
4. Build and run the service. Exercise the HTTP sequence below, using the actual seeded IDs and base URL. The example assumes `COURSE-1` has capacity two, `L1` through `L3` are eligible, and `L4` is a known learner who lacks the prerequisite.

Run the steps in order against a fresh instance.

| Step | Operation | Expected HTTP result |
| --- | --- | --- |
| 1 | Enroll `L1` | 201 `ENROLLED` |
| 2 | Enroll `L2` | 201 `ENROLLED` |
| 3 | Enroll `L3` | 201 `WAITLISTED`, position 1 |
| 4 | Enroll `L3` again | 200 `ALREADY_WAITLISTED`, position 1 |
| 5 | Request a drop for waitlisted `L3` | 409 `NOT_ENROLLED` |
| 6 | Drop enrolled `L1` | 200 `DROPPED`, with `L3` promoted |
| 7 | Drop `L1` again | 409 `NOT_ENROLLED` |
| 8 | Enroll `L4` | 422 `PREREQUISITE_NOT_MET` |

## 5. Implementation report

Report the files changed, exact build and run commands, the requests used for the smoke check, observed HTTP results, and any deviation from the design. Record which checks ran and which still need verification.

Use Prompt 4 for the focused automated acceptance suite. Include eligibility loss while waiting, a drop where nobody qualifies, invalid input with unchanged state, and the two explicit request orderings of drop then enroll and enroll then drop. Keep a separate concurrent overlap test that checks the original eligible waiter gets the seat, the new learner remains waitlisted, and capacity is respected.
