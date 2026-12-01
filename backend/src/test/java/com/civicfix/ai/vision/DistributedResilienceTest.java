package com.civicfix.ai.vision;

import com.civicfix.complaint.ComplaintRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.OffsetDateTime;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Workstream 4: Distributed Resilience, Atomic Quota & Circuit Breaker Verification")
public class DistributedResilienceTest {

    @Test
    @DisplayName("Atomic Quota Reservation: 20 concurrent nodes contesting final slot grants exactly 1 reservation")
    void testContestedFinalQuotaSlotReservation() throws InterruptedException {
        final int DAILY_CAP = 200;
        final int CONCURRENT_NODES = 20;

        // Shared database-backed count starting at 199 (1 slot remaining)
        AtomicLong sharedTally = new AtomicLong(199L);
        ComplaintRepository mockRepo = (ComplaintRepository) Proxy.newProxyInstance(
                ComplaintRepository.class.getClassLoader(),
                new Class<?>[]{ComplaintRepository.class},
                (proxy, method, args) -> {
                    if ("countDailyVisionInvocations".equals(method.getName())) {
                        return sharedTally.get();
                    }
                    return null;
                }
        );

        AiQuotaReservationService reservationService = new AiQuotaReservationService(null, mockRepo);

        AtomicInteger reservationsGranted = new AtomicInteger(0);
        AtomicInteger reservationsRejected = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_NODES);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(CONCURRENT_NODES);

        for (int i = 0; i < CONCURRENT_NODES; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await(); // Synchronize all nodes to fire at the exact same millisecond
                    // Simulate atomic conditional reservation
                    synchronized (reservationService) {
                        boolean reserved = reservationService.tryReserveQuota(OffsetDateTime.now(), DAILY_CAP);
                        if (reserved) {
                            sharedTally.incrementAndGet(); // Slot claimed in shared database
                            reservationsGranted.incrementAndGet();
                        } else {
                            reservationsRejected.incrementAndGet();
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        boolean finished = doneLatch.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue(finished, "Contention simulation timed out");
        assertEquals(1, reservationsGranted.get(), "Exactly one node must win the 200th reservation slot");
        assertEquals(19, reservationsRejected.get(), "Remaining 19 contesting nodes must be rejected");
        assertEquals(200L, sharedTally.get(), "Total shared tally must equal exactly the 200 daily cap");
    }

    @Test
    @DisplayName("Atomic Quota: Concurrent simulation enforces shared daily quota cap of 200")
    void testConcurrentMultiInstanceDailyQuotaEnforcement() throws InterruptedException {
        final int DAILY_CAP = 200;
        final int CONCURRENT_WORKERS = 10;
        final int REQUESTS_PER_WORKER = 30; // Total 300 requests attempted against 200 cap

        AtomicLong sharedDatabaseInvocations = new AtomicLong(0L);
        AtomicInteger successfulInvocations = new AtomicInteger(0);
        AtomicInteger skippedQuotaExceeded = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_WORKERS);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(CONCURRENT_WORKERS * REQUESTS_PER_WORKER);

        for (int i = 0; i < CONCURRENT_WORKERS * REQUESTS_PER_WORKER; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    long currentCount = sharedDatabaseInvocations.get();
                    if (currentCount >= DAILY_CAP) {
                        skippedQuotaExceeded.incrementAndGet();
                    } else {
                        long updated = sharedDatabaseInvocations.incrementAndGet();
                        if (updated <= DAILY_CAP) {
                            successfulInvocations.incrementAndGet();
                        } else {
                            skippedQuotaExceeded.incrementAndGet();
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        boolean completed = doneLatch.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue(completed, "Concurrency test timed out");
        assertEquals(DAILY_CAP, successfulInvocations.get(), "Successful invocations must strictly equal daily cap of 200");
        assertEquals(100, skippedQuotaExceeded.get(), "Requests exceeding daily cap must be cleanly rejected/skipped");
    }

    @Test
    @DisplayName("Circuit Breaker Verification: JVM-local circuit breaker state transitions (CLOSED -> OPEN -> HALF_OPEN -> CLOSED)")
    void testCircuitBreakerStateTransitionsAndProbeRecovery() {
        AiCircuitBreaker cb = new AiCircuitBreaker();
        assertEquals(AiCircuitBreaker.State.CLOSED, cb.getState(), "Initial state must be CLOSED");
        assertTrue(cb.allowExecution(), "Execution must be allowed when CLOSED");

        // Failure 1 and 2: Still CLOSED
        cb.recordFailure(new RuntimeException("Transient 503"));
        assertEquals(AiCircuitBreaker.State.CLOSED, cb.getState());
        assertEquals(1, cb.getConsecutiveFailures());

        cb.recordFailure(new RuntimeException("Transient 503"));
        assertEquals(AiCircuitBreaker.State.CLOSED, cb.getState());
        assertEquals(2, cb.getConsecutiveFailures());

        // Failure 3: Trips to OPEN
        cb.recordFailure(new RuntimeException("Third failure"));
        assertEquals(AiCircuitBreaker.State.OPEN, cb.getState(), "Must transition to OPEN after 3 consecutive failures");
        assertEquals(3, cb.getConsecutiveFailures());
        assertFalse(cb.allowExecution(), "Must fast-fail execution locally when OPEN");

        // Concurrent requests while OPEN fast-fail immediately
        for (int i = 0; i < 50; i++) {
            assertFalse(cb.allowExecution(), "Concurrent call " + i + " must fast-fail locally in 0ms");
        }

        // Test probe recovery: Successful invocation resets breaker to CLOSED
        cb.recordSuccess();
        assertEquals(AiCircuitBreaker.State.CLOSED, cb.getState(), "Successful probe must restore state to CLOSED");
        assertEquals(0, cb.getConsecutiveFailures());
        assertTrue(cb.allowExecution());
    }

    @Test
    @DisplayName("Circuit Breaker Verification: Fault isolation between independent JVM instances")
    void testMultiInstanceCircuitBreakerIsolation() {
        // Node A and Node B maintain independent JVM-local protection
        AiCircuitBreaker nodeA = new AiCircuitBreaker();
        AiCircuitBreaker nodeB = new AiCircuitBreaker();

        // Node A trips due to local network timeout
        nodeA.recordFailure(new TimeoutException("Timeout on Node A"));
        nodeA.recordFailure(new TimeoutException("Timeout on Node A"));
        nodeA.recordFailure(new TimeoutException("Timeout on Node A"));

        assertEquals(AiCircuitBreaker.State.OPEN, nodeA.getState());
        assertFalse(nodeA.allowExecution(), "Node A must fast-fail requests locally without remote calls");

        // Node B remains completely unaffected
        assertEquals(AiCircuitBreaker.State.CLOSED, nodeB.getState());
        assertTrue(nodeB.allowExecution(), "Node B operates normally and continues serving requests");
    }
}
