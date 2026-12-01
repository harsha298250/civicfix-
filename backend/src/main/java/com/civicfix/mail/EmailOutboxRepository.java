package com.civicfix.mail;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * EmailOutboxRepository
 *
 * High-concurrency Spring Data JPA repository for transactional email outbox jobs.
 * Provides atomic two-phase claims using FOR UPDATE SKIP LOCKED and idempotent state transitions.
 */
@Repository
public interface EmailOutboxRepository extends JpaRepository<EmailOutbox, UUID> {

    Optional<EmailOutbox> findByIdempotencyKey(String idempotencyKey);

    Optional<EmailOutbox> findByProviderMessageId(String providerMessageId);

    /**
     * Atomically selects pending or retryable outbox job IDs, or expired processing leases,
     * skipping rows locked by other worker instances.
     */
    @Query(value = "SELECT id FROM email_outbox " +
                   "WHERE (status IN ('PENDING', 'RETRYING') AND next_retry_at <= :now) " +
                   "   OR (status = 'PROCESSING' AND locked_at < :leaseExpiredBefore AND attempts < max_attempts) " +
                   "ORDER BY next_retry_at ASC " +
                   "LIMIT :batchSize FOR UPDATE SKIP LOCKED",
           nativeQuery = true)
    List<UUID> claimJobIds(@Param("now") OffsetDateTime now,
                           @Param("leaseExpiredBefore") OffsetDateTime leaseExpiredBefore,
                           @Param("batchSize") int batchSize);

    /**
     * Marks claimed job IDs as PROCESSING with worker identification and lock timestamp.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET e.status = 'PROCESSING', e.lockedAt = :now, e.lockedBy = :workerId, e.updatedAt = :now WHERE e.id IN :ids")
    int lockJobs(@Param("ids") List<UUID> ids, @Param("workerId") String workerId, @Param("now") OffsetDateTime now);

    /**
     * Records the submission timestamp when external HTTP request to provider begins.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET e.submittedAt = :submittedAt, e.updatedAt = :now WHERE e.id = :id")
    int recordSubmission(@Param("id") UUID id,
                         @Param("submittedAt") OffsetDateTime submittedAt,
                         @Param("now") OffsetDateTime now);

    /**
     * Renews the processing lease for a live worker, extending locked_at to prevent
     * concurrent steal while the worker is actively transmitting.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET e.lockedAt = :now, e.updatedAt = :now WHERE e.id = :id AND e.lockedBy = :workerId AND e.status = 'PROCESSING'")
    int renewLease(@Param("id") UUID id, @Param("workerId") String workerId, @Param("now") OffsetDateTime now);

    /**
     * Validates whether a specific worker currently holds an active PROCESSING lease.
     */
    @Query("SELECT COUNT(e) > 0 FROM EmailOutbox e WHERE e.id = :id AND e.lockedBy = :workerId AND e.status = 'PROCESSING'")
    boolean isWorkerLockOwner(@Param("id") UUID id, @Param("workerId") String workerId);

    /**
     * Settles successful transmission with strict worker fencing. Uses conditional status update so that a race condition
     * with an earlier webhook delivered/bounced/complained event does not overwrite the final status with ACCEPTED.
     * Scrubs payload_json to {} to ensure tokens are not retained at rest after transmission.
     * Requires exact worker ownership match; a null or mismatched workerId updates 0 rows.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET " +
           "e.status = CASE WHEN e.status IN ('DELIVERED', 'BOUNCED', 'COMPLAINED') THEN e.status ELSE 'ACCEPTED' END, " +
           "e.providerMessageId = :providerMessageId, " +
           "e.payloadJson = '{}', " +
           "e.lockedAt = NULL, " +
           "e.lockedBy = NULL, " +
           "e.updatedAt = :now " +
           "WHERE e.id = :id AND e.lockedBy = :workerId")
    int settleSuccess(@Param("id") UUID id,
                      @Param("workerId") String workerId,
                      @Param("providerMessageId") String providerMessageId,
                      @Param("now") OffsetDateTime now);

    /**
     * Settles retryable transmission failures with exponential backoff and strict worker fencing.
     * Requires exact worker ownership match; a null or mismatched workerId updates 0 rows.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET " +
           "e.status = CASE WHEN e.attempts + 1 >= e.maxAttempts THEN 'FAILED' ELSE 'RETRYING' END, " +
           "e.attempts = e.attempts + 1, " +
           "e.nextRetryAt = :nextRetryAt, " +
           "e.lastError = :lastError, " +
           "e.lockedAt = NULL, " +
           "e.lockedBy = NULL, " +
           "e.updatedAt = :now " +
           "WHERE e.id = :id AND e.lockedBy = :workerId")
    int settleRetryableFailure(@Param("id") UUID id,
                               @Param("workerId") String workerId,
                               @Param("nextRetryAt") OffsetDateTime nextRetryAt,
                               @Param("lastError") String lastError,
                               @Param("now") OffsetDateTime now);

    /**
     * Settles non-retryable failures (e.g. invalid recipient or 4xx rejection) with strict worker fencing.
     * Requires exact worker ownership match; a null or mismatched workerId updates 0 rows.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET " +
           "e.status = 'FAILED', " +
           "e.attempts = e.attempts + 1, " +
           "e.lastError = :lastError, " +
           "e.lockedAt = NULL, " +
           "e.lockedBy = NULL, " +
           "e.updatedAt = :now " +
           "WHERE e.id = :id AND e.lockedBy = :workerId")
    int settlePermanentFailure(@Param("id") UUID id,
                               @Param("workerId") String workerId,
                               @Param("lastError") String lastError,
                               @Param("now") OffsetDateTime now);

    /**
     * Fails jobs stuck in PROCESSING whose lease has expired and max attempts have been exhausted.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET " +
           "e.status = 'FAILED', " +
           "e.lastError = 'Processing lease expired after max attempts reached', " +
           "e.lockedAt = NULL, " +
           "e.lockedBy = NULL, " +
           "e.updatedAt = :now " +
           "WHERE e.status = 'PROCESSING' AND e.lockedAt < :leaseExpiredBefore AND e.attempts >= e.maxAttempts")
    int failExhaustedLeases(@Param("leaseExpiredBefore") OffsetDateTime leaseExpiredBefore,
                            @Param("now") OffsetDateTime now);

    /**
     * Fails jobs stuck in PROCESSING whose submission timestamp is older than 24 hours,
     * to prevent unsafe retries after Resend has expired its 24-hour idempotency guarantee.
     */
    @Transactional
    @Modifying
    @Query("UPDATE EmailOutbox e SET " +
           "e.status = 'FAILED', " +
           "e.lastError = 'Lease expired after external submission beyond 24h idempotency retention window', " +
           "e.lockedAt = NULL, " +
           "e.lockedBy = NULL, " +
           "e.updatedAt = :now " +
           "WHERE e.status = 'PROCESSING' AND e.submittedAt IS NOT NULL AND e.submittedAt < :staleSubmissionBefore")
    int failStaleSubmittedLeases(@Param("staleSubmissionBefore") OffsetDateTime staleSubmissionBefore,
                                 @Param("now") OffsetDateTime now);

    /**
     * Updates delivery status based on inbound Resend webhooks by provider message ID.
     * Prevents reverting terminal states (DELIVERED, BOUNCED, COMPLAINED).
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE email_outbox SET " +
                   "status = :newStatus, " +
                   "updated_at = :now " +
                   "WHERE provider_message_id = :providerMessageId " +
                   "  AND status NOT IN ('DELIVERED', 'BOUNCED', 'COMPLAINED')", nativeQuery = true)
    int updateStatusByProviderMessageId(@Param("providerMessageId") String providerMessageId,
                                        @Param("newStatus") String newStatus,
                                        @Param("now") OffsetDateTime now);

    /**
     * Updates delivery status based on inbound Resend webhooks by internal outbox ID (fallback correlation).
     * Prevents reverting terminal states (DELIVERED, BOUNCED, COMPLAINED) and backfills provider_message_id if absent.
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE email_outbox SET " +
                   "status = :newStatus, " +
                   "provider_message_id = COALESCE(provider_message_id, :providerMessageId), " +
                   "updated_at = :now " +
                   "WHERE id = :id " +
                   "  AND status NOT IN ('DELIVERED', 'BOUNCED', 'COMPLAINED')", nativeQuery = true)
    int updateStatusById(@Param("id") UUID id,
                         @Param("providerMessageId") String providerMessageId,
                         @Param("newStatus") String newStatus,
                         @Param("now") OffsetDateTime now);
}
