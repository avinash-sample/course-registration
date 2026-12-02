package com.example.waitlist;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;

class WaitlistServiceTest {
    private WaitlistService service;

    @BeforeEach
    void freshState() {
        service = new WaitlistService("COURSE-1", 1, "INTRO-1", Map.of(
                "L1", Set.of("INTRO-1"), "L2", Set.of("INTRO-1"),
                "L3", Set.of("INTRO-1"), "L4", Set.of("INTRO-1"),
                "L5", Set.of()));
    }

    private WaitlistService.Result enroll(String learner) { return service.enroll("COURSE-1", learner); }
    private WaitlistService.Result drop(String learner) { return service.drop("COURSE-1", learner); }
    private void state(Set<String> enrolled, String... queue) {
        assertEquals(enrolled, service.snapshot().enrolled());
        assertEquals(List.of(queue), service.snapshot().waitlist());
        assertTrue(service.snapshot().enrolled().size() <= 1);
        if (queue.length > 0) assertEquals(1, service.snapshot().enrolled().size());
    }

    @Test
    void availableSeatAndPrerequisiteFailure() {
        assertEquals("ENROLLED", enroll("L1").code());
        state(Set.of("L1"));
        assertEquals(422, enroll("L5").httpStatus());
        assertEquals("PREREQUISITE_NOT_MET", enroll("L5").code());
        state(Set.of("L1"));
    }

    @Test
    void fullOfferingAndDuplicateRequestsPreserveFifo() {
        enroll("L1");
        assertEquals("ALREADY_ENROLLED", enroll("L1").code());
        assertEquals(1, enroll("L2").waitlistPosition());
        assertEquals(2, enroll("L3").waitlistPosition());
        var duplicate = enroll("L2");
        assertEquals("ALREADY_WAITLISTED", duplicate.code());
        assertEquals(1, duplicate.waitlistPosition());
        state(Set.of("L1"), "L2", "L3");
        assertEquals("L2", drop("L1").promotion().learnerId());
        state(Set.of("L2"), "L3");
    }

    @Test
    void eligibilityLossRemovesFirstWaiterThenPromotesNextAndAllowsReapply() {
        enroll("L1"); enroll("L2"); enroll("L3");
        service.setPrerequisiteCompletedForTest("L2", false);
        assertEquals("ALREADY_WAITLISTED", enroll("L2").code());
        assertEquals("L3", drop("L1").promotion().learnerId());
        state(Set.of("L3"));
        assertEquals("PREREQUISITE_NOT_MET", enroll("L2").code());
        service.setPrerequisiteCompletedForTest("L2", true);
        assertEquals("WAITLISTED", enroll("L2").code());
        state(Set.of("L3"), "L2");
    }

    @Test
    void emptyQueueDropLeavesSeatAvailable() {
        enroll("L1");
        var result = drop("L1");
        assertEquals("DROPPED", result.code());
        assertFalse(result.promotion().promoted());
        assertNull(result.promotion().learnerId());
        state(Set.of());
        assertEquals("ENROLLED", enroll("L2").code());
    }

    @Test
    void noEligibleWaiterLeavesSeatAvailable() {
        enroll("L1"); enroll("L2"); enroll("L3");
        service.setPrerequisiteCompletedForTest("L2", false);
        service.setPrerequisiteCompletedForTest("L3", false);
        assertFalse(drop("L1").promotion().promoted());
        state(Set.of());
        assertEquals("ENROLLED", enroll("L4").code());
    }

    @Test
    void waitlistedAndRepeatedDropsPreserveState() {
        enroll("L1"); enroll("L2");
        assertEquals("NOT_ENROLLED", drop("L2").code());
        state(Set.of("L1"), "L2");
        assertEquals("L2", drop("L1").promotion().learnerId());
        var after = service.snapshot();
        assertEquals("NOT_ENROLLED", drop("L1").code());
        assertEquals(after, service.snapshot());
    }

    @Test
    void dropThenEnrollKeepsOriginalWaiterAhead() {
        enroll("L1"); enroll("L2");
        assertEquals("L2", drop("L1").promotion().learnerId());
        assertEquals("WAITLISTED", enroll("L3").code());
        state(Set.of("L2"), "L3");
    }

    @Test
    void enrollThenDropKeepsOriginalWaiterAhead() {
        enroll("L1"); enroll("L2");
        assertEquals(2, enroll("L3").waitlistPosition());
        assertEquals("L2", drop("L1").promotion().learnerId());
        state(Set.of("L2"), "L3");
    }

    @Test
    void concurrentDropAndEnrollKeepOriginalWaiterAhead() throws Exception {
        CountDownLatch dropPaused = new CountDownLatch(1);
        CountDownLatch releaseDrop = new CountDownLatch(1);
        CountDownLatch enrollmentAttempting = new CountDownLatch(1);
        AtomicReference<Thread> enrollingThread = new AtomicReference<>();
        service = new WaitlistService("COURSE-1", 1, "INTRO-1", Map.of(
                "L1", Set.of("INTRO-1"), "L2", Set.of("INTRO-1"),
                "L3", Set.of("INTRO-1")), () -> {
            dropPaused.countDown();
            try {
                if (!releaseDrop.await(5, TimeUnit.SECONDS)) throw new AssertionError("drop release timed out");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("drop interrupted", e);
            }
        });
        enroll("L1"); enroll("L2");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<WaitlistService.Result> dropping = null;
        Future<WaitlistService.Result> enrolling = null;
        try {
            dropping = pool.submit(() -> drop("L1"));
            assertTrue(dropPaused.await(3, TimeUnit.SECONDS), "drop did not pause inside lock");
            enrolling = pool.submit(() -> {
                enrollingThread.set(Thread.currentThread());
                enrollmentAttempting.countDown();
                return enroll("L3");
            });
            assertTrue(enrollmentAttempting.await(3, TimeUnit.SECONDS), "enrollment did not start");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!service.isWaitingForOfferingLockForTest(enrollingThread.get())
                    && System.nanoTime() < deadline) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
            assertTrue(service.isWaitingForOfferingLockForTest(enrollingThread.get()),
                    "enrollment never queued on the offering lock");
            releaseDrop.countDown();
            assertEquals("L2", dropping.get(3, TimeUnit.SECONDS).promotion().learnerId());
            assertEquals("WAITLISTED", enrolling.get(3, TimeUnit.SECONDS).code());
            state(Set.of("L2"), "L3");
        } finally {
            releaseDrop.countDown();
            if (dropping != null) dropping.cancel(true);
            if (enrolling != null) enrolling.cancel(true);
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS), "workers did not terminate");
        }
    }

    @Test
    void concurrentDuplicateEnrollmentUsesOneSeat() throws Exception {
        List<WaitlistService.Result> results = concurrentEnrollSameLearner("L1");
        assertEquals(1, results.stream().filter(r -> r.code().equals("ENROLLED") && r.httpStatus() == 201).count());
        assertEquals(7, results.stream().filter(r -> r.code().equals("ALREADY_ENROLLED") && r.httpStatus() == 200).count());
        state(Set.of("L1"));
        assertEquals("WAITLISTED", enroll("L2").code());
        state(Set.of("L1"), "L2");
    }

    @Test
    void concurrentDuplicateWaitlistRequestsKeepOneQueueEntryAndPosition() throws Exception {
        enroll("L1");
        List<WaitlistService.Result> results = concurrentEnrollSameLearner("L2");
        assertEquals(1, results.stream().filter(r -> r.code().equals("WAITLISTED") && r.httpStatus() == 201).count());
        assertEquals(7, results.stream().filter(r -> r.code().equals("ALREADY_WAITLISTED") && r.httpStatus() == 200).count());
        assertTrue(results.stream().allMatch(r -> r.waitlistPosition() == 1));
        assertEquals(2, enroll("L3").waitlistPosition());
        state(Set.of("L1"), "L2", "L3");
        assertEquals("L2", drop("L1").promotion().learnerId());
        state(Set.of("L2"), "L3");
    }

    private List<WaitlistService.Result> concurrentEnrollSameLearner(String learner) throws Exception {
        int workers = 8;
        CyclicBarrier barrier = new CyclicBarrier(workers + 1);
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        List<Future<WaitlistService.Result>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < workers; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(3, TimeUnit.SECONDS);
                    return enroll(learner);
                }));
            }
            barrier.await(3, TimeUnit.SECONDS);
            List<WaitlistService.Result> results = new ArrayList<>();
            for (Future<WaitlistService.Result> future : futures) results.add(future.get(3, TimeUnit.SECONDS));
            return results;
        } finally {
            for (Future<WaitlistService.Result> future : futures) future.cancel(true);
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS), "duplicate workers did not terminate");
        }
    }
}
