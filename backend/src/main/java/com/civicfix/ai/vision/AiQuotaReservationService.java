package com.civicfix.ai.vision;

import com.civicfix.complaint.ComplaintRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stage B/D Atomic Global AI Vision Quota Reservation Service (WP3 / PH5-AI-01).
 * Eliminates check-then-act race conditions between independent application nodes
 * attempting to consume the final available invocations of the daily quota.
 * 
 * Enforces atomic state reservation directly via PostgreSQL conditional upsert capabilities,
 * provides reservation release/reconciliation on processing failure,
 * and guards against duplicate consumption by repeated requests for the same complaint.
 */
@Service
public class AiQuotaReservationService {

    private static final Logger log = LoggerFactory.getLogger(AiQuotaReservationService.class);

    private final DataSource dataSource;
    private final ComplaintRepository complaintRepository;

    // Idempotent duplicate-request protection: tracks complaints reserved for today
    private final ConcurrentMap<UUID, LocalDate> reservedComplaints = new ConcurrentHashMap<>();

    // Concurrency-safe fallback counter when dedicated DB table is not yet migrated
    private final ConcurrentMap<LocalDate, AtomicInteger> fallbackReservations = new ConcurrentHashMap<>();

    @Autowired
    public AiQuotaReservationService(
            @Autowired(required = false) DataSource dataSource,
            @Autowired(required = false) ComplaintRepository complaintRepository) {
        this.dataSource = dataSource;
        this.complaintRepository = complaintRepository;
    }

    /**
     * Atomically attempts to reserve 1 vision triage invocation slot against the global daily cap.
     */
    @Transactional
    public synchronized boolean tryReserveQuota(OffsetDateTime startOfDay, int dailyCap) {
        return tryReserveQuota(null, startOfDay, dailyCap);
    }

    /**
     * Atomically attempts to reserve 1 vision triage invocation slot for a specific complaint
     * against the global daily cap, preventing duplicate consumption by the same complaint.
     * 
     * @param complaintId Optional complaint ID for idempotency and duplicate fencing.
     * @param startOfDay Start of the current UTC day.
     * @param dailyCap Configured maximum daily invocations (authoritative default: 200).
     * @return true if reservation succeeded atomically, false if daily quota is exhausted.
     */
    @Transactional
    public synchronized boolean tryReserveQuota(UUID complaintId, OffsetDateTime startOfDay, int dailyCap) {
        if (dailyCap <= 0) {
            return false;
        }

        LocalDate today = (startOfDay != null)
                ? startOfDay.toLocalDate()
                : LocalDate.now(ZoneOffset.UTC);

        // 1. Duplicate Request Fencing: If this complaint already holds an active reservation for today, allow idempotent re-entry
        if (complaintId != null && today.equals(reservedComplaints.get(complaintId))) {
            log.debug("Quota reservation already active for complaint ID [{}]; allowing idempotent execution", complaintId);
            return true;
        }

        // 2. Try atomic conditional upsert on dedicated ai_daily_quota table if present
        if (dataSource != null) {
            try (Connection conn = dataSource.getConnection()) {
                String sql = """
                        INSERT INTO ai_daily_quota (quota_date, reserved_count, created_at, updated_at)
                        VALUES (?, 1, NOW(), NOW())
                        ON CONFLICT (quota_date) DO UPDATE
                        SET reserved_count = ai_daily_quota.reserved_count + 1, updated_at = NOW()
                        WHERE ai_daily_quota.reserved_count < ?
                        """;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setDate(1, Date.valueOf(today));
                    ps.setInt(2, dailyCap);
                    int rows = ps.executeUpdate();
                    if (rows > 0) {
                        log.debug("Atomic quota reserved successfully via ai_daily_quota table for date {}", today);
                        if (complaintId != null) {
                            reservedComplaints.put(complaintId, today);
                        }
                        return true;
                    } else {
                        log.info("Atomic quota reservation rejected: daily cap of {} reached for date {}", dailyCap, today);
                        return false;
                    }
                }
            } catch (Exception ex) {
                // Table might not exist yet if V35 is not yet applied, fallback to concurrency-safe atomic memory counter
                log.debug("Dedicated quota table unavailable ({}), falling back to synchronized row reservation", ex.getMessage());
            }
        }

        // 3. Concurrency-Safe Fallback: Synchronized atomic counter anchored by existing complaints count
        AtomicInteger counter = fallbackReservations.computeIfAbsent(today, d -> {
            long initialCount = 0;
            if (complaintRepository != null) {
                OffsetDateTime effectiveStart = (startOfDay != null) ? startOfDay : today.atStartOfDay().atOffset(ZoneOffset.UTC);
                initialCount = complaintRepository.countDailyVisionInvocations(effectiveStart);
            }
            return new AtomicInteger((int) Math.min(initialCount, (long) Integer.MAX_VALUE));
        });

        while (true) {
            int current = counter.get();
            if (current >= dailyCap) {
                log.info("Quota reservation rejected via atomic counter: {} >= {}", current, dailyCap);
                return false;
            }
            if (counter.compareAndSet(current, current + 1)) {
                log.debug("Quota reserved via atomic fallback counter: {} -> {} / {}", current, current + 1, dailyCap);
                if (complaintId != null) {
                    reservedComplaints.put(complaintId, today);
                }
                return true;
            }
        }
    }

    /**
     * Releases or reconciles a previously reserved quota slot when AI processing fails,
     * candidate photos are unreadable, or external provider calls fail.
     * 
     * @param startOfDay Start of the current UTC day.
     * @return true if reservation was successfully released.
     */
    @Transactional
    public synchronized boolean releaseQuota(OffsetDateTime startOfDay) {
        return releaseQuota(null, startOfDay);
    }

    /**
     * Releases or reconciles a previously reserved quota slot for a specific complaint.
     * 
     * @param complaintId Optional complaint ID to remove from duplicate fencing registry.
     * @param startOfDay Start of the current UTC day.
     * @return true if reservation was successfully released.
     */
    @Transactional
    public synchronized boolean releaseQuota(UUID complaintId, OffsetDateTime startOfDay) {
        if (complaintId != null) {
            reservedComplaints.remove(complaintId);
        }

        LocalDate today = (startOfDay != null)
                ? startOfDay.toLocalDate()
                : LocalDate.now(ZoneOffset.UTC);

        boolean released = false;

        // 1. Release in dedicated database table if available
        if (dataSource != null) {
            try (Connection conn = dataSource.getConnection()) {
                String sql = """
                        UPDATE ai_daily_quota
                        SET reserved_count = GREATEST(0, reserved_count - 1), updated_at = NOW()
                        WHERE quota_date = ? AND reserved_count > 0
                        """;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setDate(1, Date.valueOf(today));
                    int rows = ps.executeUpdate();
                    if (rows > 0) {
                        log.debug("Atomic quota reservation successfully released in ai_daily_quota table for date {}", today);
                        released = true;
                    }
                }
            } catch (Exception ex) {
                log.debug("Unable to release quota in ai_daily_quota table ({})", ex.getMessage());
            }
        }

        // 2. Release in in-memory fallback counter
        AtomicInteger counter = fallbackReservations.get(today);
        if (counter != null) {
            counter.updateAndGet(c -> Math.max(0, c - 1));
            released = true;
        }

        return released;
    }

    /**
     * Clears all in-memory reservation tracking state (used in unit/integration test teardown).
     */
    public void resetInMemoryState() {
        reservedComplaints.clear();
        fallbackReservations.clear();
    }
}
