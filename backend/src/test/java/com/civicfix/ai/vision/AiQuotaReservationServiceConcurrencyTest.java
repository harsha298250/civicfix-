package com.civicfix.ai.vision;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("WP3 / PH5-AI-01: AI Global Quota Concurrency, Release & Duplicate Protection Tests")
public class AiQuotaReservationServiceConcurrencyTest {

    private AiQuotaReservationService service;
    private final OffsetDateTime startOfDay = OffsetDateTime.now(ZoneOffset.UTC).toLocalDate().atStartOfDay().atOffset(ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        // Initialize service in memory-safe fallback mode (zero DB dependencies needed for concurrency proof)
        service = new AiQuotaReservationService(null, null);
        service.resetInMemoryState();
    }

    @Test
    @DisplayName("Quota limit enforcement: Daily cap of 200 allows exactly 200 reservations and rejects 201st")
    void testQuotaLimitEnforcement() {
        int cap = 200;
        for (int i = 0; i < cap; i++) {
            boolean reserved = service.tryReserveQuota(startOfDay, cap);
            assertTrue(reserved, "Reservation " + (i + 1) + " must succeed");
        }

        // 201st attempt must fail
        boolean exceeded = service.tryReserveQuota(startOfDay, cap);
        assertFalse(exceeded, "Reservation exceeding daily cap must be rejected");
    }

    @Test
    @DisplayName("Concurrent request handling: 20 simultaneous threads racing for 50 quota slots")
    void testConcurrentQuotaReservations() throws InterruptedException {
        int cap = 50;
        int totalRequests = 100;
        ExecutorService executor = Executors.newFixedThreadPool(20);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(totalRequests);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);

        for (int i = 0; i < totalRequests; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await(); // Synchronize all threads to race simultaneously
                    boolean reserved = service.tryReserveQuota(startOfDay, cap);
                    if (reserved) {
                        successCount.incrementAndGet();
                    } else {
                        rejectedCount.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        // Fire all threads simultaneously
        startLatch.countDown();
        boolean completed = doneLatch.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue(completed, "All concurrent tasks must complete within timeout");
        assertEquals(cap, successCount.get(), "Exactly 'cap' reservations must succeed under concurrent race conditions");
        assertEquals(totalRequests - cap, rejectedCount.get(), "Remaining requests must be rejected without exceeding cap");
    }

    @Test
    @DisplayName("Duplicate request fencing: Repeated reservation attempts for the same complaint ID are idempotent")
    void testDuplicateRequestFencing() {
        UUID complaintId = UUID.randomUUID();
        int cap = 5;

        // First attempt succeeds and consumes 1 slot
        assertTrue(service.tryReserveQuota(complaintId, startOfDay, cap));

        // Subsequent attempts with identical complaintId return true (idempotent) without consuming extra slots
        for (int i = 0; i < 10; i++) {
            assertTrue(service.tryReserveQuota(complaintId, startOfDay, cap), "Idempotent re-entry must succeed");
        }

        // Now verify we still have 4 remaining slots available for other complaints
        for (int i = 0; i < 4; i++) {
            assertTrue(service.tryReserveQuota(UUID.randomUUID(), startOfDay, cap), "Should consume remaining slot " + (i + 2));
        }

        // Slot 6 must now be rejected
        assertFalse(service.tryReserveQuota(UUID.randomUUID(), startOfDay, cap), "Cap of 5 must now be reached");
    }

    @Test
    @DisplayName("Reservation reconciliation on failure: Releasing a reservation restores slot")
    void testQuotaReleaseReconciliation() {
        int cap = 1;
        UUID complaintId = UUID.randomUUID();

        // Consume sole available slot
        assertTrue(service.tryReserveQuota(complaintId, startOfDay, cap));
        assertFalse(service.tryReserveQuota(UUID.randomUUID(), startOfDay, cap), "Cap of 1 should be exhausted");

        // Processing fails -> release quota
        assertTrue(service.releaseQuota(complaintId, startOfDay), "Release must report success");

        // Slot should be restored and accessible again
        assertTrue(service.tryReserveQuota(UUID.randomUUID(), startOfDay, cap), "Restored slot must be claimable");
    }
}
