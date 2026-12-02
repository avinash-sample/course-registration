# Course Waitlist — provisional rubric and score

**Status:** assessment-based fallback self-assessment, **not** an official evaluator scorecard. The evaluator told the submitter: “We will not be able to provide the access to Rubric and please follow the criteria mentioned in the Assessment. You can use fall back.” Accordingly, this file uses the assessment criteria and confirmed project policies. Its score reflects repository evidence, not a prediction of the evaluator's grade.

**Scope being scored:** one configured course offering; Java 21 and Spring Boot REST API; in-memory state in one JVM; enrollment, dropping, FIFO waitlist promotion, and the submitter's confirmed policies. A database, Redis, frontend, catalog, payments, identity integrations, and multi-term registration are outside scope.

## Provisional score

| Area | Max | Current | Evidence and scoring rule |
| --- | ---: | ---: | --- |
| Enrollment, capacity, and duplicate invariants | 30 | 30 | Award for correct capacity decision, one active enrollment, one queue entry, duplicate status, and preserved FIFO position. `WaitlistService` and focused state assertions cover these. Startup capacity comes from `application.properties`, with a code fallback of 2 when the key is absent; focused configuration tests cover both and a value of 3. |
| Eligibility, drops, and promotion boundaries | 20 | 20 | Award for prerequisite check on new requests and promotion, ineligible removal, first eligible promotion, empty/no-qualifier outcomes, waitlisted and repeated drop behavior. Service tests cover each. |
| HTTP contract and invalid input | 15 | 14 | Documented outcome codes and fields are implemented and MVC-tested, including a missing DELETE learner ID. Reserve 1 for other transport-level inputs if the evaluator interprets them as `INVALID_INPUT`; see boundary table. |
| Atomicity and FIFO under overlap | 15 | 15 | One lock guards decisions and mutation. Separate request-order tests and a controlled overlap test prove an enrollment thread is queued for the lock while a drop is paused before promotion. |
| Focused automated verification | 10 | 9 | Current 17 tests pass. Reserve 1 for a same-learner concurrent duplicate test or other extra adversarial overlap check; this is stronger than the assessment's minimum. |
| Design, reproducibility, and AI-use evidence | 10 | 8 | Design, setup/run instructions, limitations, AI prompt record, Gradle run, HTTP smoke check, and container check are present. Reserve 2 until the submitter supplies their own review/verification evidence for AI-assisted work. The evaluator confirmed that a fallback assessment-based rubric may be used. |
| **Total** | **100** | **96** | **Provisional evidence-based score; not an official grade.** |

No category substitutes for the assessment's required deliverables. A severe capacity violation, duplicate enrollment, incorrect FIFO promotion, missing runnable code, or absent AI-use record should trigger a substantial score reduction regardless of the arithmetic above.

## Boundary-condition checklist

`Pass` means the current source and an automated test or recorded run support the outcome. `Source only` means implementation is visible but a focused assertion is missing. `Open` means the contract or test evidence needs clarification. The named tests are in `src/test/java/com/example/waitlist/`.

| ID | Input / state boundary | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- |
| B01 | Eligible known learner; seat open | 201 `ENROLLED`; enrolled count increases once | `availableSeatAndPrerequisiteFailure`, MVC `enrollmentDuplicateAndPromotionResponses` | Pass |
| B02 | Eligible learner; offering full | 201 `WAITLISTED`; append once with one-based position | `fullOfferingAndDuplicateRequestsPreserveFifo`, MVC response assertion | Pass |
| B03 | New learner lacks prerequisite, whether seat exists or offering is full | 422 `PREREQUISITE_NOT_MET`; no state change | Service test with occupied seat; MVC test with open seat | Pass |
| B04 | Repeat request from enrolled learner | 200 `ALREADY_ENROLLED`; no extra seat used | Service and MVC duplicate tests | Pass |
| B05 | Repeat request from waitlisted learner | 200 `ALREADY_WAITLISTED`; same relative FIFO place | Service test queues two learners and checks order and later promotion | Pass |
| B06 | Waitlisted learner loses prerequisite before repeating request | Existing waitlist status returned before eligibility recheck | `eligibilityLossRemovesFirstWaiterThenPromotesNextAndAllowsReapply` | Pass |
| B07 | Successful drop with eligible waiter | 200 `DROPPED`; first eligible waiter promoted in same operation | Service and MVC promotion tests; local HTTP smoke check | Pass |
| B08 | Front waiter becomes ineligible; next waiter eligible | Remove first from deque and membership set; promote next | Eligibility-loss test; removed learner later reapplies | Pass |
| B09 | All queued learners become ineligible | Remove all; `promotion.promoted=false`; seat remains open | `noEligibleWaiterLeavesSeatAvailable` | Pass |
| B10 | Successful drop with empty queue | `promotion.promoted=false`; seat available to next eligible request | `emptyQueueDropLeavesSeatAvailable`, MVC unfilled-drop response | Pass |
| B11 | Waitlisted learner requests drop | 409 `NOT_ENROLLED`; queue entry and position unchanged | `waitlistedAndRepeatedDropsPreserveState`; MVC drop response | Pass |
| B12 | Repeat drop after success | 409 `NOT_ENROLLED`; no second promotion or state mutation | Service snapshot and MVC response assertions | Pass |
| B13 | Malformed JSON, non-object, null, missing/blank/numeric `learnerId`, unexpected field | 400 `INVALID_INPUT` with `details`; no mutation | MVC `malformedAndInvalidBodiesDoNotChangeState` | Pass |
| B14 | Well-formed unknown learner or offering | 404 `UNKNOWN_LEARNER` or `UNKNOWN_OFFERING`; no mutation | MVC `unknownIdsDoNotChangeState` | Pass |
| B15 | Drop then new enrollment while original eligible waiter exists | Original waiter gets seat; new learner queues; capacity respected | `dropThenEnrollKeepsOriginalWaiterAhead` | Pass |
| B16 | New enrollment then drop while original eligible waiter exists | New learner queues behind original; original promoted | `enrollThenDropKeepsOriginalWaiterAhead` | Pass |
| B17 | Drop and enrollment overlap at seat-release boundary | Enrollment waits for same lock; original waiter promoted first | `concurrentDropAndEnrollKeepOriginalWaiterAhead`; package-private pause hook and `hasQueuedThread` check | Pass |
| B18 | Two overlapping enrollments for the same learner | At most one enrollment/queue entry | Same lock and duplicate logic support this by inspection; no dedicated concurrent duplicate test | Source only |
| B19 | Missing learner path segment on DELETE | 400 `INVALID_INPUT`; no state change | `missingDropLearnerIdReturnsInvalidInputWithoutMutation`; collection-level DELETE mapping | Pass |
| B20 | Unsupported content type, empty body, duplicate JSON keys | Decide whether these are part of the assessed invalid-input contract; retain unchanged state | Empty body is handled by `HttpMessageNotReadableException` in source; no focused tests for these transport/JSON parser cases | Open |
| B21 | Restart or run two service instances | State resets on restart; no shared global capacity across instances | Documented single-JVM limitation; no persistence promised | Scope limit |
| B22 | `COURSE_CAPACITY=3` overrides `course.capacity=2` in the packaged properties file | First three eligible learners enroll; fourth joins waitlist | `CapacityConfigurationTest` Spring context assertion using a system-environment property source | Pass |
| B23 | Capacity key present with value 2 or absent | Two eligible learners enroll; third joins waitlist; absent key falls back to 2 | `DefaultCapacityConfigurationTest`, `MissingCapacityConfigurationTest` | Pass |
| B24 | Capacity is zero, negative, or nonnumeric | Application must reject invalid configuration at startup | Positive values rejected by `WaitlistService` constructor; Spring conversion handles nonnumeric value; no dedicated test | Source only |

**Interpretation note:** B20 is optional hardening beyond the core two-endpoint workflow. The evaluator directed the submitter to follow the assessment criteria; this fallback rubric does not assume extra transport behavior is required unless the assessment states it.

## Assessment acceptance criteria and evidence

| Assessment criterion | Repository evidence | Result |
| --- | --- | --- |
| Eligible learner enrolls while capacity remains | `WaitlistService.enroll`; B01 and B22–B23 tests | Met |
| Full offering queues eligible learner once; duplicates do not duplicate records | Deque and queue membership set; B02, B04, B05 tests | Met |
| Dropping an enrolled learner promotes earliest eligible waiter | `WaitlistService.drop`; B07–B10 tests | Met |
| Ineligible learner never enrolled or promoted; documented skip/remove policy applied | Prerequisite checks and removal scan; B03, B06, B08, B09 tests | Met |
| Invalid and repeated requests return clear results without corrupting state | Controller validation and error results; B11–B14 and B19 tests | Met for documented requests; B20 remains optional hardening |
| Focused automated tests; concurrency where practical | 17 tests, including B15–B17, missing-ID DELETE, and capacity configuration tests | Met |
| AI engineering activity recorded and independently reviewed/verified | `AI-USE-RECORD.md` records prompts, decisions, agent checks, and read-only review | Record present; submitter's own verification result not supplied |

## Current verification record

- **Automated suite:** The AI coding agent ran `./gradlew --no-daemon clean test` after adding the capacity property, code fallback, and configuration tests. Gradle reported `BUILD SUCCESSFUL`; JUnit XML recorded 17 tests, 0 failures, 0 errors, and 0 skipped (17 passed). The environment precedence test was updated afterward and rerun with the same command. Tests run independently of Docker.
- **Local HTTP:** A fresh local instance returned 201 `ENROLLED` for `L1`, 201 `ENROLLED` for `L2`, 201 `WAITLISTED` for `L3`, then 200 `DROPPED` with `"promotion":{"promoted":true,"learnerId":"L3"}` after dropping `L1`. The eight-request handoff smoke check and exact response codes are recorded in `README.md` and `AI-USE-RECORD.md`.
- **Container:** `docker build -t course-waitlist:local .` succeeded in an earlier run. A container returned 201 `ENROLLED` for one POST request; this predates the capacity configuration change and is an optional packaging check, not test-suite evidence. The running manual container uses the earlier image.
- **Independent submitter verification:** No personally run command/scenario and observed result has been supplied. Do not mark this complete on the basis of AI-agent runs.

## Submission checklist

| Item | Status |
| --- | --- |
| Runnable Java 21 / Spring Boot code for one offering | Present |
| Focused automated tests | Present; 17 passed in the current AI-agent run |
| Design specification and editable diagrams | Present in `DESIGN.md` |
| Setup, run, test, and optional Docker instructions | Present in `README.md`; Gradle wrapper files are tracked |
| Limits and follow-up risks | Present in `README.md` and `DESIGN.md` |
| AI prompts, decisions, and verification record | Present in `AI-USE-RECORD.md` |
| Submitter's own independent verification evidence | **Still needed if required by evaluator** |
| Assessment-based fallback rubric | **Complete as a self-assessment aid:** evaluator confirmed the original rubric will not be available and fallback may be used. |
