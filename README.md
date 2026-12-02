# Course Waitlist REST API

One Java 21 / Spring Boot JVM serves a single in-memory offering. State resets on restart.

| Demo data | Value |
| --- | --- |
| Offering | `COURSE-1`, capacity 2 by default |
| Required prerequisite | `INTRO-1` |
| Known learners who completed `INTRO-1` | `L1`, `L2`, `L3`, `L5` |
| Known learner without `INTRO-1` | `L4` |

## Build and run

Install a Java 21 JDK and make it available as `java` on `PATH` (or set `JAVA_HOME` to that JDK). A fresh checkout includes `gradlew`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`, `settings.gradle`, and `build.gradle`. The wrapper downloads Gradle 8.10.2 on first use, so the first build also needs network access to Gradle and Maven Central. No separate Gradle installation is needed.

```sh
./gradlew --no-daemon clean test
./gradlew --no-daemon bootJar
java -jar build/libs/course-waitlist-0.1.0.jar
```

Set the number of enrollment seats with `course.capacity` in `src/main/resources/application.properties` before building. If the key is absent, the service defaults to 2 seats. For a different capacity without rebuilding, set the `COURSE_CAPACITY` environment variable when starting the process; it overrides the properties file. For example, `COURSE_CAPACITY=3 java -jar build/libs/course-waitlist-0.1.0.jar`. The value must be a positive integer and is fixed until restart. The waitlist itself has no fixed size. The walkthrough below assumes two seats.

The API listens on port 8080 by default. In another terminal, run this walkthrough against a fresh instance:

```sh
curl -i -H 'Content-Type: application/json' -d '{"learnerId":"L1"}' http://localhost:8080/offerings/COURSE-1/enrollments
curl -i -H 'Content-Type: application/json' -d '{"learnerId":"L2"}' http://localhost:8080/offerings/COURSE-1/enrollments
curl -i -H 'Content-Type: application/json' -d '{"learnerId":"L3"}' http://localhost:8080/offerings/COURSE-1/enrollments
curl -i -X DELETE http://localhost:8080/offerings/COURSE-1/enrollments/L1
```

The first two requests return **201 `ENROLLED`**. The third returns **201 `WAITLISTED`**, `waitlistPosition: 1`. The drop returns **200 `DROPPED`** with `"promotion":{"promoted":true,"learnerId":"L3"}`.

For a longer manual API check, import [Course-Waitlist.postman_collection.json](Course-Waitlist.postman_collection.json) into Postman. It contains 25 ordered requests with response assertions and defaults to `http://localhost:8080`. Run it against a fresh container state; `docker restart course-waitlist-manual` resets the in-memory demo data when needed. Test-only prerequisite changes and controlled lock overlap are covered by Gradle tests rather than public HTTP requests.

## Optional container run

```sh
docker build -t course-waitlist:local .
docker run --rm -p 8080:8080 course-waitlist:local
```

For a container with three seats, run `docker run --rm -p 8080:8080 -e COURSE_CAPACITY=3 course-waitlist:local`. This override uses the same image; editing the packaged properties file instead requires rebuilding the jar or image.

The multi-stage Dockerfile builds the boot jar with Gradle and runs it on Java 21. The image uses a non-root user.

## Verification and limits

**Automated tests:** `./gradlew --no-daemon clean test` ran 20 tests: 20 passed, 0 failed, 0 skipped. Service tests cover queue order, prerequisite changes, drops, both request orders, a controlled drop/enrollment overlap, and concurrent duplicate requests. Spring MVC tests cover success and error responses, including unsupported content type, empty body, duplicate JSON keys, and a missing learner ID on DELETE. Spring context tests verify environment override, the packaged default, and the fallback when the key is absent.

**HTTP smoke check:** A fresh local instance passed these eight sequential requests, using `POST /offerings/COURSE-1/enrollments` with the shown `learnerId` or `DELETE /offerings/COURSE-1/enrollments/{learnerId}`:

| Request | Observed result |
| --- | --- |
| POST `L1` | 201 `ENROLLED` |
| POST `L2` | 201 `ENROLLED` |
| POST `L3` | 201 `WAITLISTED`, position 1 |
| POST `L3` again | 200 `ALREADY_WAITLISTED`, position 1 |
| DELETE `L3` | 409 `NOT_ENROLLED` |
| DELETE `L1` | 200 `DROPPED`, promoted `L3` |
| DELETE `L1` again | 409 `NOT_ENROLLED` |
| POST `L4` | 422 `PREREQUISITE_NOT_MET` |

**Container check:** `docker build -t course-waitlist:local .` succeeded. A container started with `docker run --rm -d --name course-waitlist-smoke -p 18080:8080 course-waitlist:local` returned 201 `ENROLLED` for POST `L1` on port 18080, then was stopped.

No persistence, authentication, or cross-JVM coordination is included. See [DESIGN.md](DESIGN.md) for the contract and concurrency rationale.

## Submission status

Runnable code, focused tests, this setup guide, the design specification, a brief limits summary, and the [AI-use record](AI-USE-RECORD.md) are present. The record separates AI-agent checks from submitter verification; no separate independent verification result from the submitter has been reported. The evaluator confirmed that the original rubric will not be provided and instructed the submitter to follow the assessment criteria, allowing a fallback. The [assessment-based fallback scorecard](Course-Registration-Rubric-Score.md) evaluates current evidence and boundary conditions; it is not an official score.
