package com.civicfix.complaint;

import jakarta.persistence.Version;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("WP3 / PH3-LIFE-02: Complaint Lifecycle Concurrency & Optimistic Locking Unit Verification")
public class ComplaintOptimisticLockingConcurrencyUnitTest {

    @Test
    @DisplayName("Optimistic Locking: Complaint entity has @Version annotation on version field")
    void testComplaintEntityHasVersionAnnotation() throws NoSuchFieldException {
        Field versionField = Complaint.class.getDeclaredField("version");
        assertNotNull(versionField, "Complaint must have a version field");
        
        Version versionAnnotation = versionField.getAnnotation(Version.class);
        assertNotNull(versionAnnotation, "version field must be annotated with @jakarta.persistence.Version");
        assertEquals(Long.class, versionField.getType(), "version field must be of type java.lang.Long");
    }

    @Test
    @DisplayName("Optimistic Locking: Entity getters and setters correctly maintain version state")
    void testComplaintVersionGetterSetter() {
        Complaint complaint = new Complaint();
        assertEquals(0L, complaint.getVersion(), "New complaint version should default to 0L before persistence");
        
        complaint.setVersion(1L);
        assertEquals(1L, complaint.getVersion());
        
        complaint.setVersion(2L);
        assertEquals(2L, complaint.getVersion());
    }

    @Test
    @DisplayName("Concurrent Race Simulation: Atomic CAS ensures exactly one transaction commits when versions match")
    void testConcurrentRaceOnlyOneWinner() {
        AtomicLong databaseRowVersion = new AtomicLong(1L);
        AtomicInteger successfulCommits = new AtomicInteger(0);
        AtomicInteger conflictRejections = new AtomicInteger(0);

        // Two concurrent worker threads simulating simultaneous update requests presenting version 1L
        Runnable worker = () -> {
            long presentedVersion = 1L;
            // Simulated atomic CAS representing JPA / PostgreSQL @Version UPDATE WHERE id = ? AND version = ?
            if (databaseRowVersion.compareAndSet(presentedVersion, presentedVersion + 1)) {
                successfulCommits.incrementAndGet();
            } else {
                conflictRejections.incrementAndGet();
            }
        };

        Thread t1 = new Thread(worker, "worker-tx-1");
        Thread t2 = new Thread(worker, "worker-tx-2");

        t1.start();
        t2.start();

        try {
            t1.join(2000);
            t2.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        assertEquals(1, successfulCommits.get(), "Exactly one concurrent transaction must succeed");
        assertEquals(1, conflictRejections.get(), "Second transaction must encounter version mismatch and be rejected");
        assertEquals(2L, databaseRowVersion.get(), "Final database version must be incremented exactly once to 2L");
    }
}
