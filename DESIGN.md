# Course Waitlist REST API — implemented design

## Scope and decisions

This is a single-offering, single-JVM Java 21 / Spring Boot REST service with in-memory state. The offering and known learners are seeded in `CourseWaitlistApplication` at startup. No database, Redis, frontend, authentication, or administrative API is included. The behavior and HTTP mappings below describe the implemented contract.

## REST contract

The API has one configured offering, identified in the URL. JSON responses always include a stable `code` and human-readable `message`. `learnerId` is a nonblank string. An unknown learner or offering is invalid. A request body must be a JSON object with `learnerId`; unknown JSON fields are rejected. A single request is processed synchronously, including any promotion it triggers.

### Enroll: `POST /offerings/{offeringId}/enrollments`

Request: `{"learnerId":"L1"}`. The service checks for an existing enrollment or queue entry *before* checking current prerequisite completion, so a repeat request preserves its existing status even if eligibility has since changed.

| Condition | HTTP | Response example |
|---|---:|---|
| Seat available; prerequisite met | 201 | `{"code":"ENROLLED","message":"Learner enrolled","learnerId":"L1","status":"ENROLLED"}` |
| Full; prerequisite met | 201 | `{"code":"WAITLISTED","message":"Learner added to waitlist","learnerId":"L1","status":"WAITLISTED","waitlistPosition":1}` |
| Already enrolled | 200 | `{"code":"ALREADY_ENROLLED","message":"Learner is already enrolled","learnerId":"L1","status":"ENROLLED"}` |
| Already waitlisted | 200 | `{"code":"ALREADY_WAITLISTED","message":"Learner is already waitlisted","learnerId":"L1","status":"WAITLISTED","waitlistPosition":1}` |
| New request; prerequisite unmet | 422 | `{"code":"PREREQUISITE_NOT_MET","message":"Offering prerequisite is not completed","learnerId":"L1"}` |

`waitlistPosition` is a one-based snapshot. It can later change as other learners leave or are removed; the duplicate request never changes the learner's relative place.

### Drop: `DELETE /offerings/{offeringId}/enrollments/{learnerId}`

| Condition | HTTP | Response example |
|---|---:|---|
| Enrolled learner dropped; another promoted | 200 | `{"code":"DROPPED","message":"Enrollment dropped","learnerId":"L1","promotion":{"promoted":true,"learnerId":"L2"}}` |
| Enrolled learner dropped; none promoted | 200 | `{"code":"DROPPED","message":"Enrollment dropped","learnerId":"L1","promotion":{"promoted":false,"learnerId":null}}` |
| Waitlisted learner or repeated drop | 409 | `{"code":"NOT_ENROLLED","message":"Learner is not enrolled","learnerId":"L1"}` |

The promotion result is part of the successful drop response, so the caller knows whether the freed seat was filled. A waitlisted learner's drop leaves their queue entry untouched. `DELETE` is intentionally result-idempotent in state, while a repeated request reports `NOT_ENROLLED`.

### Invalid input and error shape

Use `{"code":"INVALID_INPUT","message":"...","details":[...]}` for malformed or empty JSON, duplicate JSON keys, unsupported content types, blank/missing IDs, wrong field types, or unsupported fields (400). A DELETE to the collection path without `{learnerId}` also returns this error. Return `{"code":"UNKNOWN_LEARNER","message":"Unknown learner ID"}` (404) for a well-formed but unknown learner ID and `{"code":"UNKNOWN_OFFERING","message":"Unknown offering ID"}` (404) for an unknown offering. Each validation failure precedes mutation and leaves all state unchanged. No endpoint is provided to remove a waitlisted learner from the queue.

## In-memory state and demo data

One `WaitlistService` instance owns the fixed `offeringId`, `capacity`, and `prerequisiteId`; a mutable enrolled set, FIFO deque, and queue membership set. Invariants after each completed operation: `0 <= enrolled.size() <= capacity`; no duplicate queue entries; no learner both enrolled and waitlisted; queue order is insertion order; and a nonempty waitlist implies `enrolled.size() == capacity`. The membership set and deque change together under one lock.

A separate in-memory learner registry holds known learner IDs and each learner's completed-prerequisite set. The registry is read under the *same* offering lock for enrollment and promotion, so eligibility cannot change midway through those operations. For this bounded service, the offering lock also guards test-only eligibility changes. Production REST endpoints do not expose changes to prerequisite completion.

At startup, `CourseWaitlistApplication` seeds `COURSE-1` with capacity read from `course.capacity` in `application.properties` and prerequisite `INTRO-1`. A `COURSE_CAPACITY` environment variable overrides the packaged property; if neither is present, the code falls back to capacity 2. Capacity must be positive and remains fixed for the life of that JVM; the FIFO waitlist has no fixed size. Known learners `L1`, `L2`, `L3`, and `L5` have completed the prerequisite; `L4` has not. Tests construct fresh state directly, generally with capacity 1, and Spring context tests check environment precedence, the packaged default, and missing-key fallback. A package-private fixture method changes prerequisite completion under the lock to simulate losing eligibility after joining the queue. Each test gets an isolated service instance.

After duplicate and prerequisite checks, an enrollment request checks capacity: it enrolls the eligible learner if a seat is available, or appends them to the FIFO waitlist if full. Enrollment never promotes a waitlisted learner. Promotion runs only after a successful enrolled-learner drop, as part of that same locked operation. The drop scan removes ineligible waiters, promotes the first eligible waiter if one exists, and otherwise leaves the seat available. Thus a completed operation never leaves a nonempty waitlist with an open seat: a successful drop either fills the seat from the queue or empties the queue before returning.

## Editable diagrams

```plantuml
@startuml
left to right direction
actor Learner
rectangle "Course Waitlist REST Service" {
  usecase "Request enrollment" as Enroll
  usecase "Join FIFO waitlist\nwhen full" as Waitlist
  usecase "Drop enrolled seat" as Drop
  usecase "Promote first eligible\nwaitlisted learner" as Promote
}
Learner --> Enroll
Learner --> Drop
Waitlist ..> Enroll : <<extend>>
Promote ..> Drop : <<extend>> [successful drop]
@enduml
```

```mermaid
flowchart LR
    Caller[HTTP caller] --> API
    subgraph JVM[One Spring Boot JVM]
      API[REST controller + validation + error mapping] --> Logic[Course waitlist service]
      Logic --> Prereq["In-memory learner registry<br/>and prerequisite data"]
      Logic --> State["In-memory offering state<br/>capacity, enrolled set, FIFO queue"]
      Lock[One offering lock] -. guards .-> Logic
      Lock -. guards .-> Prereq
      Lock -. guards .-> State
    end
```

## Atomicity and overlapping requests

All reads and writes for an enrollment decision, duplicate check, eligibility check, capacity check, queue insertion, drop, eligibility scan, removal of ineligible queue entries, and promotion run under one offering lock. The drop and its entire promotion scan hold that lock continuously. The same lock guards updates to prerequisite completion in tests. A single lock is proportionate for one offering and one JVM; no operation publishes a partially updated state.

The concurrent test uses a package-private hook that pauses a drop after the enrolled learner is removed but before the promotion scan, while the lock is still held. It starts an enrollment worker and checks `ReentrantLock.hasQueuedThread` for that worker before releasing the drop. This establishes actual contention at the critical point, rather than merely starting two threads together. The hook and lock-queue check exist only to make this timing observable in tests; the production constructor supplies a no-op hook. Bounded waits and `finally` cleanup release the paused drop even on assertion failure.

FIFO order is the order in which *distinct eligible enrollment requests acquire the offering lock and append to the queue*. HTTP arrival order is not guaranteed when requests overlap. A duplicate does not append or move an existing entry.

Suppose the offering is full, `L2` is eligible and waiting, `L1` drops, and `L3` requests enrollment concurrently. If the drop takes the lock first, it removes `L1` and promotes `L2` before releasing the lock; `L3` then sees a full offering and joins the end of the queue. If `L3` takes the lock first, it sees the full offering and appends behind `L2`; the later drop promotes `L2`. In either order, `L3` cannot take the freed seat ahead of `L2`. If `L2` has lost eligibility, the scan removes `L2` and considers the next queued learner, including `L3` if it has already joined. If no queued learner qualifies, the seat remains available. Repeated enrollments or drops serialize through the same lock and cannot change capacity or position twice.

## Focused test map

| Acceptance behavior | Focused test and expected outcome |
|---|---|
| Available capacity and prerequisite | Eligible learner gets `ENROLLED`/201; enrolled count rises once. Ineligible new request gets `PREREQUISITE_NOT_MET`/422 with unchanged state. |
| Full capacity and FIFO | Eligible learners receive `WAITLISTED`/201 in insertion order; a drop promotes the earliest eligible one. |
| Duplicates preserve state | Repeat enrolled request gets `ALREADY_ENROLLED`/200. Repeat waitlisted request gets `ALREADY_WAITLISTED`/200 with the same position; a later drop confirms the original FIFO order. |
| Eligibility loss during wait | Queue `L2` then `L3`, revoke `L2`'s completion, drop an enrolled learner: `L2` is removed and `L3` is promoted. `L2` can reapply after eligibility is restored. |
| Nobody qualifies | Revoke all queued learners' completion, then drop: all are removed, `promotion.promoted=false`, and one seat remains available. |
| Waitlisted or repeated drop | Both return `NOT_ENROLLED`/409. Waitlisted learner's position and the rest of the queue remain unchanged; a repeated enrolled drop does not trigger another promotion. |
| Invalid requests | Malformed/missing/blank ID gets 400; unknown learner or offering gets 404. Snapshot enrollment and queue before/after to prove no mutation. |
| Drop then enroll | With an eligible learner waiting, complete the drop first: the original waiter is promoted; the new eligible learner then joins the waitlist; enrolled count equals capacity. |
| Enroll then drop | With an eligible learner waiting and a full offering, complete the new enrollment request first: the new learner joins behind the original waiter; the drop promotes the original waiter; enrolled count equals capacity. |
| Concurrent overlap | Pause the drop inside the lock after seat release, verify the enrollment thread is queued for that lock, then finish promotion. Assert the original eligible waiter gets the seat, the new learner is waitlisted, and capacity is respected. |

## Limits and remaining design assumptions

State and demo prerequisite data disappear on restart; the single lock and in-memory queue support one JVM only. Multiple instances would not share state or preserve global capacity and FIFO order. Promotion scans the queue linearly and may remove several ineligible entries; this is acceptable for the bounded assessment but would need measurement for large queues. The API has no authentication, so callers are assumed trusted for this local demo. HTTP mappings in the contract above are implemented, including 409 for `NOT_ENROLLED`, 422 for prerequisite failure, and 404 for unknown IDs.

## Verification and submission status

The latest recorded automated run, `./gradlew --no-daemon clean test`, completed with 14 passed, 0 failed, and 0 skipped. A separate eight-request HTTP smoke check against a fresh local instance produced the outcomes listed in `README.md`. A separate optional container build succeeded, and one enrollment request to the running container returned 201 `ENROLLED`. These checks are agent-run results; no independent verification result from the submitter has been supplied.

The implementation, focused tests, design specification, setup instructions, limits summary, and `AI-USE-RECORD.md` are present. The record distinguishes AI-agent checks from submitter verification; no separate submitter verification result was supplied. The evaluator confirmed that the original rubric will not be provided and allowed an assessment-based fallback. `Course-Registration-Rubric-Score.md` is that provisional local scorecard, not an official score.
