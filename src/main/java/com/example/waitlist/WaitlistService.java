package com.example.waitlist;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

final class WaitlistService {
    record Result(int httpStatus, String code, String message, String learnerId,
                  String status, Integer waitlistPosition, Promotion promotion) {}
    record Promotion(boolean promoted, String learnerId) {}
    record Snapshot(Set<String> enrolled, java.util.List<String> waitlist) {}

    private final String offeringId;
    private final int capacity;
    private final String prerequisiteId;
    private final Map<String, Set<String>> completedPrerequisites;
    private final Set<String> enrolled = new HashSet<>();
    private final Deque<String> waitlist = new ArrayDeque<>();
    private final Set<String> queued = new HashSet<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final Runnable afterSeatReleasedForTest;

    WaitlistService(String offeringId, int capacity, String prerequisiteId,
                    Map<String, Set<String>> learners) {
        this(offeringId, capacity, prerequisiteId, learners, () -> {});
    }

    // Test seam: runs inside the offering lock between releasing a seat and scanning the queue.
    WaitlistService(String offeringId, int capacity, String prerequisiteId,
                    Map<String, Set<String>> learners, Runnable afterSeatReleasedForTest) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.offeringId = offeringId;
        this.capacity = capacity;
        this.prerequisiteId = prerequisiteId;
        this.afterSeatReleasedForTest = afterSeatReleasedForTest;
        this.completedPrerequisites = new HashMap<>();
        learners.forEach((id, completed) -> this.completedPrerequisites.put(id, new HashSet<>(completed)));
    }

    Result enroll(String offering, String learner) {
        lock.lock();
        try {
            Result invalid = validate(offering, learner);
            if (invalid != null) return invalid;
            if (enrolled.contains(learner))
                return result(200, "ALREADY_ENROLLED", "Learner is already enrolled", learner, "ENROLLED", null, null);
            if (queued.contains(learner))
                return result(200, "ALREADY_WAITLISTED", "Learner is already waitlisted", learner, "WAITLISTED", position(learner), null);
            if (!eligible(learner))
                return result(422, "PREREQUISITE_NOT_MET", "Offering prerequisite is not completed", learner, null, null, null);
            if (enrolled.size() < capacity) {
                enrolled.add(learner);
                return result(201, "ENROLLED", "Learner enrolled", learner, "ENROLLED", null, null);
            }
            waitlist.addLast(learner);
            queued.add(learner);
            return result(201, "WAITLISTED", "Learner added to waitlist", learner, "WAITLISTED", waitlist.size(), null);
        } finally {
            lock.unlock();
        }
    }

    Result drop(String offering, String learner) {
        lock.lock();
        try {
            Result invalid = validate(offering, learner);
            if (invalid != null) return invalid;
            if (!enrolled.remove(learner))
                return result(409, "NOT_ENROLLED", "Learner is not enrolled", learner, null, null, null);
            afterSeatReleasedForTest.run();
            String promoted = null;
            while (!waitlist.isEmpty()) {
                String candidate = waitlist.removeFirst();
                queued.remove(candidate);
                if (eligible(candidate)) {
                    enrolled.add(candidate);
                    promoted = candidate;
                    break;
                }
            }
            return result(200, "DROPPED", "Enrollment dropped", learner, null, null,
                    new Promotion(promoted != null, promoted));
        } finally {
            lock.unlock();
        }
    }

    private Result validate(String offering, String learner) {
        if (!offeringId.equals(offering))
            return result(404, "UNKNOWN_OFFERING", "Unknown offering ID", null, null, null, null);
        if (!completedPrerequisites.containsKey(learner))
            return result(404, "UNKNOWN_LEARNER", "Unknown learner ID", null, null, null, null);
        return null;
    }

    private boolean eligible(String learner) {
        return completedPrerequisites.get(learner).contains(prerequisiteId);
    }

    private int position(String learner) {
        int position = 1;
        for (String id : waitlist) {
            if (id.equals(learner)) return position;
            position++;
        }
        throw new IllegalStateException("Queue membership out of sync");
    }

    private static Result result(int httpStatus, String code, String message, String learner,
                                 String status, Integer position, Promotion promotion) {
        return new Result(httpStatus, code, message, learner, status, position, promotion);
    }

    void setPrerequisiteCompletedForTest(String learner, boolean completed) {
        lock.lock();
        try {
            Set<String> prerequisites = completedPrerequisites.get(learner);
            if (prerequisites == null) throw new IllegalArgumentException("Unknown learner");
            if (completed) prerequisites.add(prerequisiteId);
            else prerequisites.remove(prerequisiteId);
        } finally {
            lock.unlock();
        }
    }

    Snapshot snapshot() {
        lock.lock();
        try {
            return new Snapshot(Set.copyOf(enrolled), new ArrayList<>(waitlist));
        } finally {
            lock.unlock();
        }
    }

    boolean isWaitingForOfferingLockForTest(Thread thread) {
        return lock.hasQueuedThread(thread);
    }
}
