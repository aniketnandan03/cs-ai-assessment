package com.charles.schwab.ai_assessment.service;

import com.charles.schwab.ai_assessment.config.RegistrationProperties;
import com.charles.schwab.ai_assessment.exception.AlreadyRegisteredException;
import com.charles.schwab.ai_assessment.exception.IneligibleLearnerException;
import com.charles.schwab.ai_assessment.exception.WaitlistFullException;
import com.charles.schwab.ai_assessment.model.RegistrationStatus;
import com.charles.schwab.ai_assessment.model.RemovalResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistrationServiceTest {

    private RegistrationService service;

    @BeforeEach
    void setUp() {
        service = newService();
    }

    private static RegistrationService newService() {
        RegistrationProperties properties = new RegistrationProperties(
                new RegistrationProperties.Capacity(10),
                new RegistrationProperties.Capacity(15),
                List.of("LEARNER-101", "LEARNER-202"));
        return new RegistrationService(properties, new ConfiguredEligibilityPolicy(properties));
    }

    // ---- Acceptance criteria 1, 3, 4: eligibility ("prerequisite") rule ----

    @Test
    void ineligibleLearnerIsRejectedOnDirectEnrollment() {
        assertThatThrownBy(() -> service.register("LEARNER-101"))
                .isInstanceOf(IneligibleLearnerException.class)
                .hasMessage("Learner is ineligible for promotion. Contact Administrator.")
                .extracting("code").isEqualTo("CS-0201");

        assertThat(service.enrolledCount()).isZero();
        assertThat(service.waitlistSize()).isZero();
        // rejection leaves no record: a repeat is rejected the same way, not as a duplicate
        assertThatThrownBy(() -> service.register("LEARNER-101")).isInstanceOf(IneligibleLearnerException.class);
    }

    @Test
    void ineligibleCheckIsCaseInsensitive() {
        assertThatThrownBy(() -> service.register("learner-202")).isInstanceOf(IneligibleLearnerException.class);
    }

    @Test
    void ineligibleRejectionDoesNotConsumeASeat() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.register("LEARNER-101")).isInstanceOf(IneligibleLearnerException.class);
        }
        fill(10);
        assertThat(service.enrolledCount()).isEqualTo(10);
    }

    @Test
    void eligibleLearnerWithSimilarIdIsEnrolled() {
        assertThat(service.register("LEARNER-1011")).isEqualTo(RegistrationStatus.ENROLLED);
        assertThat(service.register("LEARNER-303")).isEqualTo(RegistrationStatus.ENROLLED);
    }

    @Test
    void promotionSkipsIneligibleHeadAndReportsFailure() {
        fill(10);
        service.register("LEARNER-101"); // enrollment full -> waitlisted
        service.register("w2");
        service.register("w3");

        RemovalResponse result = service.removeEnrolled("u1");

        assertThat(result.status()).isEqualTo("success");
        assertThat(result.newEnroll()).isEqualTo("w2");
        assertThat(result.newEnrollFailure()).containsExactly("LEARNER-101");
        assertThat(service.enrolledCount()).isEqualTo(10);
        assertThat(service.waitlistSize()).isEqualTo(1); // w3 only; the ineligible learner was dropped
    }

    @Test
    void ineligibleLearnerSkippedAtPromotionIsNeverEnrolledAndHasNoStaleStatus() {
        fill(10);
        service.register("LEARNER-101");
        service.register("w2");
        service.removeEnrolled("u1");

        // status was cleared: the ineligible learner is neither enrolled nor waitlisted any more
        assertThat(service.removeEnrolled("LEARNER-101").status()).isEqualTo("failure");
        assertThat(service.removeWaitlisted("LEARNER-101").status()).isEqualTo("failure");
    }

    @Test
    void promotionSkipsConsecutiveIneligibleLearners() {
        fill(10);
        service.register("LEARNER-101");
        service.register("LEARNER-202");
        service.register("w3");

        RemovalResponse result = service.removeEnrolled("u1");

        assertThat(result.newEnroll()).isEqualTo("w3");
        assertThat(result.newEnrollFailure()).containsExactly("LEARNER-101", "LEARNER-202");
    }

    @Test
    void noEligibleWaitlistedLearnerLeavesSeatFreeAndStillSucceeds() {
        fill(10);
        service.register("LEARNER-101");
        service.register("LEARNER-202");

        RemovalResponse result = service.removeEnrolled("u1");

        assertThat(result.status()).isEqualTo("success");
        assertThat(result.newEnroll()).isNull();
        assertThat(result.newEnrollFailure()).containsExactly("LEARNER-101", "LEARNER-202");
        assertThat(service.enrolledCount()).isEqualTo(9);
        assertThat(service.waitlistSize()).isZero();
        // the free seat is usable again
        assertThat(service.register("late")).isEqualTo(RegistrationStatus.ENROLLED);
    }

    @Test
    void eligibleHeadProducesNoFailureField() {
        fill(11);
        RemovalResponse result = service.removeEnrolled("u1");
        assertThat(result.newEnroll()).isEqualTo("u11");
        assertThat(result.newEnrollFailure()).isNull();
    }

    @Test
    void ineligibleLearnerIsNeverEnrolledUnderConcurrentDrops() throws Exception {
        fill(10);
        service.register("LEARNER-101");
        service.register("a");
        service.register("LEARNER-202");
        service.register("b");
        service.register("c");

        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<RemovalResponse>> futures = new java.util.ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            String userId = "u" + i;
            futures.add(pool.submit(() -> {
                start.await();
                return service.removeEnrolled(userId);
            }));
        }
        start.countDown();
        java.util.Set<String> promoted = new java.util.HashSet<>();
        java.util.Set<String> failed = new java.util.HashSet<>();
        for (Future<RemovalResponse> f : futures) {
            RemovalResponse r = f.get(10, TimeUnit.SECONDS);
            assertThat(r.status()).isEqualTo("success");
            promoted.add(r.newEnroll());
            if (r.newEnrollFailure() != null) {
                failed.addAll(r.newEnrollFailure());
            }
        }
        pool.shutdown();

        assertThat(promoted).containsExactlyInAnyOrder("a", "b", "c");
        assertThat(failed).containsExactlyInAnyOrder("LEARNER-101", "LEARNER-202");
        assertThat(service.enrolledCount()).isEqualTo(10);
        assertThat(service.waitlistSize()).isZero();
    }

    @Test
    void enrollsFirstTenUsers() {
        for (int i = 1; i <= 10; i++) {
            assertThat(service.register("u" + i)).isEqualTo(RegistrationStatus.ENROLLED);
        }
    }

    @Test
    void waitlistsUsersBeyondEnrollCapacity() {
        for (int i = 1; i <= 10; i++) {
            service.register("u" + i);
        }
        for (int i = 11; i <= 25; i++) {
            assertThat(service.register("u" + i)).isEqualTo(RegistrationStatus.WAITLISTED);
        }
    }

    @Test
    void rejectsWhenEnrollmentAndWaitlistFull() {
        for (int i = 1; i <= 25; i++) {
            service.register("u" + i);
        }
        assertThatThrownBy(() -> service.register("u26"))
                .isInstanceOf(WaitlistFullException.class)
                .hasMessage("Too many people are waiting, try after sometime.")
                .extracting("code").isEqualTo("CS-1011");
    }

    @Test
    void rejectsDuplicateEnrolledUser() {
        service.register("u1");
        assertThatThrownBy(() -> service.register("u1"))
                .isInstanceOf(AlreadyRegisteredException.class)
                .hasMessage("User is already enrolled")
                .extracting("code").isEqualTo("CS-0101");
    }

    @Test
    void rejectsDuplicateWaitlistedUser() {
        for (int i = 1; i <= 10; i++) {
            service.register("u" + i);
        }
        service.register("w1");
        assertThatThrownBy(() -> service.register("w1"))
                .isInstanceOf(AlreadyRegisteredException.class)
                .hasMessage("User is already in waiting list")
                .extracting("code").isEqualTo("CS-0101");
    }

    private void fill(int count) {
        for (int i = 1; i <= count; i++) {
            service.register("u" + i);
        }
    }

    @Test
    void removeEnrolledPromotesWaitlistHeadInFifoOrder() {
        fill(12); // u1..u10 enrolled, u11, u12 waitlisted

        RemovalResponse first = service.removeEnrolled("u1");
        assertThat(first.status()).isEqualTo("success");
        assertThat(first.newEnroll()).isEqualTo("u11");

        // promoted user's status cache entry is ENROLLED now
        assertThatThrownBy(() -> service.register("u11"))
                .isInstanceOf(AlreadyRegisteredException.class)
                .hasMessage("User is already enrolled");
        // promoted user can be removed as an enrolled user
        assertThat(service.removeEnrolled("u2").newEnroll()).isEqualTo("u12");
        assertThat(service.removeEnrolled("u11").status()).isEqualTo("success");
    }

    @Test
    void removeEnrolledWithEmptyWaitlistPromotesNobody() {
        fill(3);
        RemovalResponse result = service.removeEnrolled("u1");
        assertThat(result.status()).isEqualTo("success");
        assertThat(result.newEnroll()).isNull();
        // cache entry removed, so the user can register again
        assertThat(service.register("u1")).isEqualTo(RegistrationStatus.ENROLLED);
    }

    @Test
    void removeEnrolledFailsForUnknownOrWaitlistedUser() {
        fill(11); // u11 waitlisted
        RemovalResponse unknown = service.removeEnrolled("nobody");
        assertThat(unknown.status()).isEqualTo("failure");
        assertThat(unknown.reason()).isEqualTo("User is not enrolled");

        assertThat(service.removeEnrolled("u11").status()).isEqualTo("failure");
    }

    @Test
    void removeWaitlistedRemovesUserWithoutPromotion() {
        fill(12); // u11, u12 waitlisted
        RemovalResponse result = service.removeWaitlisted("u11");
        assertThat(result.status()).isEqualTo("success");
        assertThat(result.newEnroll()).isNull();

        // u12 is now the head of the queue
        assertThat(service.removeEnrolled("u1").newEnroll()).isEqualTo("u12");
        // u11 may register again
        assertThat(service.register("u11")).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    @Test
    void removeWaitlistedFailsForEnrolledOrUnknownUser() {
        fill(11);
        RemovalResponse enrolledUser = service.removeWaitlisted("u1");
        assertThat(enrolledUser.status()).isEqualTo("failure");
        assertThat(enrolledUser.reason()).isEqualTo("User is not in waiting list");

        assertThat(service.removeWaitlisted("nobody").status()).isEqualTo("failure");
    }

    @Test
    void concurrentRemovalsPromoteEachWaitlistedUserExactlyOnce() throws Exception {
        fill(25); // 10 enrolled, 15 waitlisted
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<RemovalResponse>> futures = new java.util.ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            String userId = "u" + i;
            futures.add(pool.submit(() -> {
                start.await();
                return service.removeEnrolled(userId);
            }));
        }
        start.countDown();
        java.util.Set<String> promoted = new java.util.HashSet<>();
        for (Future<RemovalResponse> f : futures) {
            RemovalResponse r = f.get(10, TimeUnit.SECONDS);
            assertThat(r.status()).isEqualTo("success");
            promoted.add(r.newEnroll());
        }
        pool.shutdown();

        assertThat(promoted).containsExactlyInAnyOrder(
                "u11", "u12", "u13", "u14", "u15", "u16", "u17", "u18", "u19", "u20");
    }

    // ---- Acceptance criteria 2 & 5: duplicates and invalid/repeated drops keep state intact ----

    @Test
    void duplicateWaitlistRequestDoesNotCreateDuplicateRecord() {
        fill(10);
        service.register("w1");
        assertThatThrownBy(() -> service.register("w1")).isInstanceOf(AlreadyRegisteredException.class);

        assertThat(service.waitlistSize()).isEqualTo(1);
        // w1 is promoted once; the waitlist is then empty so a second drop promotes nobody
        assertThat(service.removeEnrolled("u1").newEnroll()).isEqualTo("w1");
        assertThat(service.removeEnrolled("u2").newEnroll()).isNull();
    }

    @Test
    void duplicateEnrollRequestDoesNotConsumeASecondSeat() {
        service.register("u1");
        assertThatThrownBy(() -> service.register("u1")).isInstanceOf(AlreadyRegisteredException.class);
        assertThat(service.enrolledCount()).isEqualTo(1);
    }

    @Test
    void repeatedDropFailsAndDoesNotPromoteTwice() {
        fill(12); // u11, u12 waitlisted
        RemovalResponse first = service.removeEnrolled("u1");
        assertThat(first.newEnroll()).isEqualTo("u11");

        RemovalResponse second = service.removeEnrolled("u1");
        assertThat(second.status()).isEqualTo("failure");
        assertThat(second.reason()).isEqualTo("User is not enrolled");
        assertThat(second.newEnroll()).isNull();

        // the repeat drop changed nothing: still 10 enrolled and u12 still waiting
        assertThat(service.enrolledCount()).isEqualTo(10);
        assertThat(service.waitlistSize()).isEqualTo(1);
    }

    @Test
    void repeatedWaitlistDropFails() {
        fill(11);
        assertThat(service.removeWaitlisted("u11").status()).isEqualTo("success");
        RemovalResponse again = service.removeWaitlisted("u11");
        assertThat(again.status()).isEqualTo("failure");
        assertThat(again.reason()).isEqualTo("User is not in waiting list");
        assertThat(service.waitlistSize()).isZero();
    }

    @Test
    void failedDropsDoNotCorruptCapacity() {
        fill(25);
        service.removeEnrolled("ghost");
        service.removeWaitlisted("ghost");
        service.removeEnrolled("u11");   // waitlisted user passed to the enrolled drop
        service.removeWaitlisted("u1");  // enrolled user passed to the waitlist drop

        assertThat(service.enrolledCount()).isEqualTo(10);
        assertThat(service.waitlistSize()).isEqualTo(15);
        assertThatThrownBy(() -> service.register("late")).isInstanceOf(WaitlistFullException.class);
    }

    @Test
    void dropOpensExactlyOneSeatThatIsFilledByWaitlistBeforeNewcomers() {
        fill(25);
        service.removeEnrolled("u1");
        // seat went to u11; enrollment is full again and the waitlist has one free slot
        assertThat(service.enrolledCount()).isEqualTo(10);
        assertThat(service.waitlistSize()).isEqualTo(14);
        assertThat(service.register("late")).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    // ---- Acceptance criterion 6: focused concurrency tests ----

    @Test
    void concurrentDuplicateRequestsForSameUserSucceedOnce() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger duplicates = new AtomicInteger();
        List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.register("same");
                    success.incrementAndGet();
                } catch (AlreadyRegisteredException e) {
                    duplicates.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(success.get()).isEqualTo(1);
        assertThat(duplicates.get()).isEqualTo(threads - 1);
        assertThat(service.enrolledCount()).isEqualTo(1);
    }

    @Test
    void concurrentRegistrationsAndDropsKeepCapacityInvariants() throws Exception {
        fill(25); // 10 enrolled, 15 waitlisted
        int newcomers = 30;
        ExecutorService pool = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger registered = new AtomicInteger();
        AtomicInteger dropped = new AtomicInteger();
        List<Future<?>> futures = new java.util.ArrayList<>();

        for (int i = 1; i <= 10; i++) {
            String userId = "u" + i;
            futures.add(pool.submit(() -> {
                start.await();
                if (service.removeEnrolled(userId).isSuccess()) {
                    dropped.incrementAndGet();
                }
                return null;
            }));
        }
        for (int i = 0; i < newcomers; i++) {
            String userId = "n" + i;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.register(userId);
                    registered.incrementAndGet();
                } catch (WaitlistFullException ignored) {
                    // allowed when the system is momentarily full
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(dropped.get()).isEqualTo(10);
        // waitlist supply (15) always covers the 10 freed seats, so enrollment ends full
        assertThat(service.enrolledCount()).isEqualTo(10);
        assertThat(service.waitlistSize()).isLessThanOrEqualTo(15);
        // nobody lost or duplicated: initial 25 - drops + successful newcomers
        assertThat(service.enrolledCount() + service.waitlistSize())
                .isEqualTo(25 - dropped.get() + registered.get());
    }

    @Test
    void concurrentRegistrationsRespectCapacities() throws Exception {
        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger enrolled = new AtomicInteger();
        AtomicInteger waitlisted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String userId = "u" + i;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    RegistrationStatus s = service.register(userId);
                    (s == RegistrationStatus.ENROLLED ? enrolled : waitlisted).incrementAndGet();
                } catch (WaitlistFullException e) {
                    rejected.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(enrolled.get()).isEqualTo(10);
        assertThat(waitlisted.get()).isEqualTo(15);
        assertThat(rejected.get()).isEqualTo(25);
    }
}
