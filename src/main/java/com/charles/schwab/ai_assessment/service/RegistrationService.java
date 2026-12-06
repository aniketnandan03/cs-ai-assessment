package com.charles.schwab.ai_assessment.service;

import com.charles.schwab.ai_assessment.config.RegistrationProperties;
import com.charles.schwab.ai_assessment.exception.AlreadyRegisteredException;
import com.charles.schwab.ai_assessment.exception.IneligibleLearnerException;
import com.charles.schwab.ai_assessment.exception.WaitlistFullException;
import com.charles.schwab.ai_assessment.model.RegistrationStatus;
import com.charles.schwab.ai_assessment.model.RemovalResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * In-memory registration state. All mutations of the enrolled set, waitlist and
 * status cache happen under a single lock so they stay consistent with each other.
 */
@Service
public class RegistrationService {

    private final int enrollMax;
    private final Set<String> enrolled = new HashSet<>();
    private final BlockingQueue<String> waitlist;
    private final Map<String, String> statusCache = new ConcurrentHashMap<>();
    private final ReentrantLock lock = new ReentrantLock();

    private final EligibilityPolicy eligibilityPolicy;

    public RegistrationService(RegistrationProperties properties, EligibilityPolicy eligibilityPolicy) {
        this.eligibilityPolicy = eligibilityPolicy;
        this.enrollMax = properties.enroll().maxCount();
        this.waitlist = new ArrayBlockingQueue<>(properties.waitlist().maxCount());
    }

    /** Number of currently enrolled users (read under the lock). */
    public int enrolledCount() {
        lock.lock();
        try {
            return enrolled.size();
        } finally {
            lock.unlock();
        }
    }

    /** Number of currently waitlisted users (read under the lock). */
    public int waitlistSize() {
        lock.lock();
        try {
            return waitlist.size();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Enrolls the user if a seat is free, otherwise waitlists them.
     *
     * @throws AlreadyRegisteredException if the user is already enrolled or waitlisted (CS-0101)
     * @throws WaitlistFullException      if enrollment and waitlist are both full (CS-1011)
     * @throws IneligibleLearnerException if a seat is free but the learner is ineligible (CS-0201)
     */
    public RegistrationStatus register(String userId) {
        lock.lock();
        try {
            String existing = statusCache.get(userId);
            if (existing != null) {
                throw new AlreadyRegisteredException(RegistrationStatus.valueOf(existing));
            }
            if (enrolled.size() < enrollMax) {
                if (!eligibilityPolicy.isEligible(userId)) {
                    throw new IneligibleLearnerException();
                }
                enrolled.add(userId);
                statusCache.put(userId, RegistrationStatus.ENROLLED.name());
                return RegistrationStatus.ENROLLED;
            }
            if (waitlist.offer(userId)) {
                statusCache.put(userId, RegistrationStatus.WAITLISTED.name());
                return RegistrationStatus.WAITLISTED;
            }
            throw new WaitlistFullException();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes an enrolled user and promotes the head of the waitlist (if any) into the freed seat.
     * Validation, removal and promotion (including the status cache update) happen atomically.
     */
    public RemovalResponse removeEnrolled(String userId) {
        lock.lock();
        try {
            boolean marked = RegistrationStatus.ENROLLED.name().equals(statusCache.get(userId));
            if (!marked || !enrolled.contains(userId)) {
                return RemovalResponse.failure("User is not enrolled");
            }
            enrolled.remove(userId);
            statusCache.remove(userId);

            // Promote the earliest eligible waitlisted learner. Ineligible learners met on the way
            // are rejected from promotion: removed from the waitlist, status cleared, and reported.
            List<String> failed = new ArrayList<>();
            String promoted = null;
            String candidate;
            while (promoted == null && (candidate = waitlist.poll()) != null) {
                if (eligibilityPolicy.isEligible(candidate)) {
                    enrolled.add(candidate);
                    statusCache.put(candidate, RegistrationStatus.ENROLLED.name());
                    promoted = candidate;
                } else {
                    statusCache.remove(candidate);
                    failed.add(candidate);
                }
            }
            return RemovalResponse.success(promoted, failed);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes a waitlisted user. No promotion happens as no enrollment seat is freed.
     */
    public RemovalResponse removeWaitlisted(String userId) {
        lock.lock();
        try {
            boolean marked = RegistrationStatus.WAITLISTED.name().equals(statusCache.get(userId));
            if (!marked || !waitlist.remove(userId)) {
                return RemovalResponse.failure("User is not in waiting list");
            }
            statusCache.remove(userId);
            return RemovalResponse.success(null);
        } finally {
            lock.unlock();
        }
    }
}
