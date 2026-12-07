package com.civicfix.mail;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.annotation.PreDestroy;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * EmailOutboxService
 *
 * Implements high-reliability transactional outbox delivery for all outbound emails.
 * Uses a Two-Phase Claim & Lease pattern with FOR UPDATE SKIP LOCKED to ensure:
 * 1. Outbox jobs are enqueued atomically with business transactions (zero dual-write inconsistency).
 * 2. Database connections and locks are NOT held during external HTTP requests to Resend.
 * 3. Expired leases and crashes are recovered automatically without duplicate transmissions.
 * 4. Tokens at rest in the payload are encrypted with AES-256-GCM and scrubbed upon delivery acceptance.
 */
@Service
public class EmailOutboxService {

    private static final Logger log = LoggerFactory.getLogger(EmailOutboxService.class);

    private final EmailOutboxRepository outboxRepository;
    private final ResendEmailService resendEmailService;
    private final AesGcmEncryptionHelper encryptionHelper;
    private final SuppressionService suppressionService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Value("${civicfix.outbox.lease-duration-seconds:300}")
    private int leaseDurationSeconds = 300; // 5 minutes

    @Value("${civicfix.outbox.batch-size:25}")
    private int batchSize = 25;

    @Value("${civicfix.outbox.heartbeat-interval-seconds:60}")
    private long heartbeatIntervalSeconds = 60;
    private long heartbeatIntervalMs = 60_000;

    private final String workerId;
    private final ScheduledExecutorService heartbeatScheduler;
    private final boolean ownsScheduler;

    public EmailOutboxService(EmailOutboxRepository outboxRepository,
                              ResendEmailService resendEmailService,
                              AesGcmEncryptionHelper encryptionHelper) {
        this("worker-" + UUID.randomUUID().toString().substring(0, 8), outboxRepository, resendEmailService, encryptionHelper, null, null);
    }

    public EmailOutboxService(EmailOutboxRepository outboxRepository,
                              ResendEmailService resendEmailService,
                              AesGcmEncryptionHelper encryptionHelper,
                              SuppressionService suppressionService) {
        this("worker-" + UUID.randomUUID().toString().substring(0, 8), outboxRepository, resendEmailService, encryptionHelper, suppressionService, null);
    }

    public EmailOutboxService(String workerId,
                              EmailOutboxRepository outboxRepository,
                              ResendEmailService resendEmailService,
                              AesGcmEncryptionHelper encryptionHelper,
                              SuppressionService suppressionService) {
        this(workerId, outboxRepository, resendEmailService, encryptionHelper, suppressionService, null);
    }

    @Autowired
    public EmailOutboxService(EmailOutboxRepository outboxRepository,
                              ResendEmailService resendEmailService,
                              AesGcmEncryptionHelper encryptionHelper,
                              @Autowired(required = false) SuppressionService suppressionService,
                              @Autowired(required = false) PlatformTransactionManager transactionManager) {
        this("worker-" + UUID.randomUUID().toString().substring(0, 8), outboxRepository, resendEmailService, encryptionHelper, suppressionService, transactionManager);
    }

    public EmailOutboxService(String workerId,
                              EmailOutboxRepository outboxRepository,
                              ResendEmailService resendEmailService,
                              AesGcmEncryptionHelper encryptionHelper,
                              SuppressionService suppressionService,
                              PlatformTransactionManager transactionManager) {
        this(workerId, outboxRepository, resendEmailService, encryptionHelper, suppressionService, transactionManager, 60_000, null);
    }

    public EmailOutboxService(String workerId,
                              EmailOutboxRepository outboxRepository,
                              ResendEmailService resendEmailService,
                              AesGcmEncryptionHelper encryptionHelper,
                              SuppressionService suppressionService,
                              PlatformTransactionManager transactionManager,
                              long heartbeatIntervalMs,
                              ScheduledExecutorService heartbeatScheduler) {
        this.workerId = workerId;
        this.outboxRepository = outboxRepository;
        this.resendEmailService = resendEmailService;
        this.encryptionHelper = encryptionHelper;
        this.suppressionService = suppressionService;
        this.transactionTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
        this.objectMapper = new ObjectMapper();
        this.heartbeatIntervalMs = heartbeatIntervalMs > 0 ? heartbeatIntervalMs : 60_000;
        this.heartbeatIntervalSeconds = Math.max(1, this.heartbeatIntervalMs / 1000);
        if (heartbeatScheduler != null) {
            this.heartbeatScheduler = heartbeatScheduler;
            this.ownsScheduler = false;
        } else {
            this.heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "outbox-heartbeat-" + (workerId != null ? workerId : "default"));
                t.setDaemon(true);
                return t;
            });
            this.ownsScheduler = true;
        }
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setHeartbeatIntervalMs(long intervalMs) {
        this.heartbeatIntervalMs = intervalMs;
        this.heartbeatIntervalSeconds = Math.max(1, intervalMs / 1000);
    }

    public long getHeartbeatIntervalMs() {
        return heartbeatIntervalMs;
    }

    public ScheduledExecutorService getHeartbeatScheduler() {
        return heartbeatScheduler;
    }

    @PreDestroy
    public void shutdown() {
        if (ownsScheduler && heartbeatScheduler != null && !heartbeatScheduler.isShutdown()) {
            heartbeatScheduler.shutdownNow();
        }
    }

    public boolean isDeliveryConfigured() {
        return resendEmailService != null && resendEmailService.isConfigured();
    }

    /**
     * Enqueues an email outbox record atomically within the caller's active database transaction.
     * Encrypts sensitive fields (e.g. password reset URLs) using AES-256-GCM before writing to PostgreSQL.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public EmailOutbox enqueueEmail(String idempotencyKey, String recipientEmail, String subject,
                                    String emailType, Map<String, Object> payload) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "outbox_" + UUID.randomUUID();
        }

        Optional<EmailOutbox> existing = outboxRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            log.info("[OUTBOX] Job with idempotency key {} already exists. Skipping duplicate enqueue.", idempotencyKey);
            return existing.get();
        }

        Map<String, Object> sanitizedPayload = new HashMap<>(payload != null ? payload : Collections.emptyMap());

        // Encrypt sensitive token fields if present
        if (sanitizedPayload.containsKey("resetUrl")) {
            String rawUrl = String.valueOf(sanitizedPayload.get("resetUrl"));
            sanitizedPayload.put("resetUrlEncrypted", encryptionHelper.encrypt(rawUrl));
            sanitizedPayload.remove("resetUrl");
        }
        if (sanitizedPayload.containsKey("verificationUrl")) {
            String rawUrl = String.valueOf(sanitizedPayload.get("verificationUrl"));
            sanitizedPayload.put("verificationUrlEncrypted", encryptionHelper.encrypt(rawUrl));
            sanitizedPayload.remove("verificationUrl");
        }
        if (sanitizedPayload.containsKey("rawToken")) {
            String rawToken = String.valueOf(sanitizedPayload.get("rawToken"));
            sanitizedPayload.put("rawTokenEncrypted", encryptionHelper.encrypt(rawToken));
            sanitizedPayload.remove("rawToken");
        }

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(sanitizedPayload);
        } catch (Exception ex) {
            log.error("[OUTBOX] Failed to serialize email payload for {}: {}", maskEmail(recipientEmail), ex.getMessage());
            payloadJson = "{}";
        }

        EmailOutbox outbox = new EmailOutbox(idempotencyKey, recipientEmail, subject, emailType, payloadJson);
        if (suppressionService != null && suppressionService.isSuppressed(recipientEmail)) {
            outbox.setStatus("FAILED");
            outbox.setLastError("Recipient address is suppressed due to prior bounce or complaint");
            EmailOutbox saved = outboxRepository.save(outbox);
            log.warn("[OUTBOX] Enqueued {} email for suppressed recipient {} - marked FAILED immediately",
                    emailType, maskEmail(recipientEmail));
            return saved;
        }

        EmailOutbox saved = outboxRepository.save(outbox);
        log.info("[OUTBOX] Enqueued {} email for recipient {} with idempotencyKey {}",
                emailType, maskEmail(recipientEmail), idempotencyKey);
        return saved;
    }

    /**
     * Two-Phase Claim: Claims up to batchSize jobs with FOR UPDATE SKIP LOCKED.
     * The transaction commits immediately in ~5ms, releasing the database connection
     * before any HTTP calls are initiated.
     */
    public List<EmailOutbox> claimBatch(int limit) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> doClaimBatch(limit));
        }
        return doClaimBatch(limit);
    }

    private List<EmailOutbox> doClaimBatch(int limit) {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime leaseExpiredBefore = now.minusSeconds(leaseDurationSeconds);

        // Fail any expired leases where max attempts have already been reached
        outboxRepository.failExhaustedLeases(leaseExpiredBefore, now);

        // Fail any expired leases where submission occurred > 24 hours ago (Resend idempotency window expired)
        outboxRepository.failStaleSubmittedLeases(now.minusHours(24), now);

        List<UUID> claimedIds = outboxRepository.claimJobIds(now, leaseExpiredBefore, limit > 0 ? limit : batchSize);
        if (claimedIds.isEmpty()) {
            return Collections.emptyList();
        }

        outboxRepository.lockJobs(claimedIds, workerId, now);
        return outboxRepository.findAllById(claimedIds);
    }

    /**
     * Renews the processing lease for this worker, extending locked_at to prevent concurrent steals.
     */
    public boolean renewLease(UUID jobId) {
        OffsetDateTime now = OffsetDateTime.now();
        int renewed = outboxRepository.renewLease(jobId, workerId, now);
        if (renewed > 0) {
            log.debug("[OUTBOX] Worker {} renewed lease for job {}", workerId, jobId);
            return true;
        } else {
            log.warn("[OUTBOX] Worker {} failed to renew lease for job {} (fenced out or not in PROCESSING)", workerId, jobId);
            return false;
        }
    }

    /**
     * Checks if this worker is currently the recognized lock owner of the specified job.
     */
    public boolean isOwner(UUID jobId) {
        return outboxRepository.isWorkerLockOwner(jobId, workerId);
    }

    /**
     * Dispatches a single claimed outbox job via Resend REST API and settles the status conditionally.
     * Automatically performs a lease renewal heartbeat before dispatch to verify active ownership
     * and extend locked_at.
     */
    public void processJob(EmailOutbox job) {
        if (job == null || job.getId() == null) {
            return;
        }

        AtomicBoolean leaseActive = new AtomicBoolean(true);
        ScheduledFuture<?> heartbeatTask = null;

        try {
            // 1. Initial Heartbeat: Renew lease and verify active ownership immediately before external dispatch.
            // If the lease was stolen by another worker or expired, renewLease returns false.
            if (!renewLease(job.getId())) {
                log.warn("[OUTBOX] Worker {} is fenced out of job {} (lease lost or expired). Aborting dispatch.", workerId, job.getId());
                return;
            }

            // 2. Continuous Heartbeat: Start background periodic renewal to protect long-running dispatches
            if (heartbeatIntervalMs > 0 && heartbeatScheduler != null && !heartbeatScheduler.isShutdown()) {
                heartbeatTask = heartbeatScheduler.scheduleAtFixedRate(() -> {
                    try {
                        if (!leaseActive.get()) {
                            return;
                        }
                        boolean renewed = renewLease(job.getId());
                        if (!renewed) {
                            leaseActive.set(false);
                            log.warn("[OUTBOX] Worker {} periodic heartbeat failed to extend lease for job {} (ownership lost or stolen).",
                                    workerId, job.getId());
                        } else {
                            log.debug("[OUTBOX] Worker {} periodic heartbeat extended lease for job {}", workerId, job.getId());
                        }
                    } catch (Exception ex) {
                        log.warn("[OUTBOX] Worker {} periodic heartbeat error for job {}: {}", workerId, job.getId(), ex.getMessage());
                    }
                }, heartbeatIntervalMs, heartbeatIntervalMs, TimeUnit.MILLISECONDS);
            }

            if (suppressionService != null && suppressionService.isSuppressed(job.getRecipientEmail())) {
                log.warn("[OUTBOX] Skipping dispatch for suppressed recipient {}", maskEmail(job.getRecipientEmail()));
                ResendEmailService.ResendDispatchResult suppressedResult = new ResendEmailService.ResendDispatchResult(
                        false, null, 422, "Recipient is suppressed due to prior bounce or complaint", false);
                settleJob(job.getId(), job.getAttempts(), suppressedResult);
                return;
            }

            OffsetDateTime submissionTime = OffsetDateTime.now();
            recordSubmissionTime(job.getId(), submissionTime);
            job.setSubmittedAt(submissionTime);

            String htmlContent = buildHtmlContent(job);

            Map<String, String> tags = new HashMap<>();
            tags.put("idempotency_key", job.getIdempotencyKey());
            tags.put("outbox_id", job.getId().toString());
            tags.put("email_type", job.getEmailType());

            ResendEmailService.ResendDispatchResult result = resendEmailService.sendEmailWithDetails(
                    job.getRecipientEmail(),
                    job.getSubject(),
                    htmlContent,
                    job.getIdempotencyKey(),
                    tags
            );

            // 3. Post-Dispatch Ownership Verification:
            // If the periodic heartbeat failed during HTTP transmission, abort settlement immediately
            if (!leaseActive.get()) {
                log.warn("[OUTBOX] Worker {} lost lease during HTTP transmission for job {}. Aborting settlement to prevent state corruption.",
                        workerId, job.getId());
                return;
            }

            settleJob(job.getId(), job.getAttempts(), result);
        } catch (Exception ex) {
            log.error("[OUTBOX] Unexpected error processing outbox job {}: {}", job.getId(), ex.getMessage(), ex);
            if (leaseActive.get()) {
                ResendEmailService.ResendDispatchResult fallbackResult = new ResendEmailService.ResendDispatchResult(
                        false, null, 0, "Internal processor error: " + ex.getMessage(), true);
                settleJob(job.getId(), job.getAttempts(), fallbackResult);
            }
        } finally {
            // 4. Reliable Cleanup: Unconditionally cancel heartbeat task to avoid leaking background tasks
            if (heartbeatTask != null) {
                heartbeatTask.cancel(true);
            }
        }
    }

    private void recordSubmissionTime(UUID jobId, OffsetDateTime submissionTime) {
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status ->
                    outboxRepository.recordSubmission(jobId, submissionTime, submissionTime)
            );
        } else {
            outboxRepository.recordSubmission(jobId, submissionTime, submissionTime);
        }
    }

    /**
     * Settles the state of an outbox job in an independent short transaction (~5ms) with strict worker fencing.
     */
    public void settleJob(UUID jobId, int currentAttempts, ResendEmailService.ResendDispatchResult result) {
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalArgumentException("Worker identity must not be null or blank for outbox settlement");
        }
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> doSettleJob(jobId, currentAttempts, result));
        } else {
            doSettleJob(jobId, currentAttempts, result);
        }
    }

    private void doSettleJob(UUID jobId, int currentAttempts, ResendEmailService.ResendDispatchResult result) {
        OffsetDateTime now = OffsetDateTime.now();
        int updatedRows;
        if (result.success()) {
            updatedRows = outboxRepository.settleSuccess(jobId, workerId, result.providerMessageId(), now);
            if (updatedRows > 0) {
                log.info("[OUTBOX] Worker {} settled job {} as ACCEPTED with provider ID {}", workerId, jobId, result.providerMessageId());
            } else {
                log.warn("[OUTBOX] Worker {} fenced out while settling SUCCESS for job {}. Lease lost to another worker or already terminal.", workerId, jobId);
            }
        } else if (result.retryable()) {
            long backoffSeconds = calculateBackoffSeconds(currentAttempts + 1);
            OffsetDateTime nextRetry = now.plusSeconds(backoffSeconds);
            updatedRows = outboxRepository.settleRetryableFailure(jobId, workerId, nextRetry, result.errorMessage(), now);
            if (updatedRows > 0) {
                log.warn("[OUTBOX] Worker {} settled job {} as RETRYING (attempt {}). Next retry at {} (+{}s): {}",
                        workerId, jobId, currentAttempts + 1, nextRetry, backoffSeconds, result.errorMessage());
            } else {
                log.warn("[OUTBOX] Worker {} fenced out while settling RETRYABLE failure for job {}.", workerId, jobId);
            }
        } else {
            updatedRows = outboxRepository.settlePermanentFailure(jobId, workerId, result.errorMessage(), now);
            if (updatedRows > 0) {
                log.error("[OUTBOX] Worker {} permanently failed job {} (non-retryable): {}", workerId, jobId, result.errorMessage());
            } else {
                log.warn("[OUTBOX] Worker {} fenced out while settling PERMANENT failure for job {}.", workerId, jobId);
            }
        }
    }

    /**
     * Executes a batch delivery cycle.
     * Note: Intentionally NOT annotated with @Transactional to ensure that external HTTP calls
     * to Resend are executed without holding open any database connection or transaction.
     */
    public int processPendingBatch() {
        List<EmailOutbox> claimedJobs = claimBatch(batchSize);
        if (claimedJobs.isEmpty()) {
            return 0;
        }

        log.debug("[OUTBOX] Worker {} claimed {} jobs for dispatch", workerId, claimedJobs.size());
        for (EmailOutbox job : claimedJobs) {
            processJob(job);
        }
        return claimedJobs.size();
    }

    private String buildHtmlContent(EmailOutbox job) {
        Map<String, Object> data = parsePayload(job.getPayloadJson());

        return switch (job.getEmailType()) {
            case "EMAIL_VERIFICATION" -> {
                String name = (String) data.getOrDefault("name", "Citizen");
                String verificationUrl = resolveDecryptedField(data, "verificationUrlEncrypted", "verificationUrl");
                yield resendEmailService.buildEmailVerificationHtml(name, verificationUrl);
            }
            case "STAFF_ACTIVATION_INVITE" -> {
                String name = (String) data.getOrDefault("fullName", data.getOrDefault("name", "Municipal Staff"));
                String activationUrl = resolveDecryptedField(data, "activationUrlEncrypted", "activationUrl");
                yield resendEmailService.buildEmailVerificationHtml(name, activationUrl);
            }
            case "PASSWORD_RESET" -> {
                String resetUrl = resolveDecryptedField(data, "resetUrlEncrypted", "resetUrl");
                yield resendEmailService.buildPasswordResetHtml(resetUrl);
            }
            case "PASSWORD_RESET_CONFIRMATION" -> {
                String name = (String) data.getOrDefault("name", "Citizen");
                yield resendEmailService.buildPasswordResetConfirmationHtml(name);
            }
            case "WELCOME" -> {
                String name = (String) data.getOrDefault("name", "Citizen");
                yield resendEmailService.buildWelcomeHtml(name);
            }
            case "COMPLAINT_SUBMITTED" -> {
                String citizenName = (String) data.getOrDefault("citizenName", "Resident");
                String refId = (String) data.getOrDefault("referenceId", "");
                String title = (String) data.getOrDefault("title", "");
                String category = (String) data.getOrDefault("category", "");
                String ward = (String) data.getOrDefault("ward", "");
                yield resendEmailService.buildComplaintSubmittedHtml(citizenName, refId, title, category, ward);
            }
            case "COMPLAINT_STATUS_UPDATE" -> {
                String citizenName = (String) data.getOrDefault("citizenName", "Resident");
                String refId = (String) data.getOrDefault("referenceId", "");
                String title = (String) data.getOrDefault("title", "");
                String oldStatus = (String) data.getOrDefault("oldStatus", "");
                String newStatus = (String) data.getOrDefault("newStatus", "");
                String notes = (String) data.getOrDefault("notes", "");
                yield resendEmailService.buildComplaintStatusUpdateHtml(citizenName, refId, title, oldStatus, newStatus, notes);
            }
            case "COMPLAINT_ASSIGNMENT" -> {
                String recipientName = (String) data.getOrDefault("recipientName", "Field Worker");
                String role = (String) data.getOrDefault("role", "Technician");
                String refId = (String) data.getOrDefault("referenceId", "");
                String title = (String) data.getOrDefault("title", "");
                String priority = (String) data.getOrDefault("priority", "MEDIUM");
                String ward = (String) data.getOrDefault("ward", "");
                yield resendEmailService.buildComplaintAssignmentHtml(recipientName, role, refId, title, priority, ward);
            }
            case "NEW_COMPLAINT_ALERT" -> {
                String officerName = (String) data.getOrDefault("officerName", "");
                String refId = (String) data.getOrDefault("referenceId", "");
                String title = (String) data.getOrDefault("title", "");
                String priority = (String) data.getOrDefault("priority", "MEDIUM");
                String ward = (String) data.getOrDefault("ward", "");
                yield resendEmailService.buildNewComplaintAlertHtml(officerName, refId, title, priority, ward);
            }
            default -> (String) data.getOrDefault("htmlContent", "<p>" + escapeHtml(job.getSubject()) + "</p>");
        };
    }

    private String escapeHtml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#x27;");
    }

    private String resolveDecryptedField(Map<String, Object> data, String encryptedKey, String plainKey) {
        if (data.containsKey(encryptedKey)) {
            String encrypted = String.valueOf(data.get(encryptedKey));
            return encryptionHelper.decrypt(encrypted);
        }
        if (data.containsKey(plainKey)) {
            return String.valueOf(data.get(plainKey));
        }
        return "";
    }

    private Map<String, Object> parsePayload(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank() || "{}".equals(payloadJson.trim())) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(payloadJson, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("[OUTBOX] Failed to deserialize payload JSON: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    private long calculateBackoffSeconds(int attempt) {
        return switch (attempt) {
            case 1 -> 30L;
            case 2 -> 120L;
            case 3 -> 600L;
            case 4 -> 1800L;
            default -> 7200L;
        };
    }

    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "***";
        }
        int atIndex = email.indexOf('@');
        String local = email.substring(0, atIndex);
        String domain = email.substring(atIndex);
        if (local.length() <= 2) {
            return local.charAt(0) + "***" + domain;
        }
        return local.charAt(0) + "***" + local.charAt(local.length() - 1) + domain;
    }
}
