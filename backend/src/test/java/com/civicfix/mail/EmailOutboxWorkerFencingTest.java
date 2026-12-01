package com.civicfix.mail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailOutboxWorkerFencingTest {

    private EmailOutboxRepository outboxRepository;
    private ResendEmailService resendEmailService;
    private SuppressionService suppressionService;
    private AesGcmEncryptionHelper encryptionHelper;

    private EmailOutboxService worker1Service;
    private EmailOutboxService worker2Service;

    @BeforeEach
    void setUp() {
        outboxRepository = mock(EmailOutboxRepository.class);
        resendEmailService = mock(ResendEmailService.class);
        suppressionService = mock(SuppressionService.class);
        encryptionHelper = new AesGcmEncryptionHelper("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");

        // Two distinct worker instances with explicit worker identities
        worker1Service = new EmailOutboxService("worker-alpha", outboxRepository, resendEmailService, encryptionHelper, suppressionService);
        worker2Service = new EmailOutboxService("worker-beta", outboxRepository, resendEmailService, encryptionHelper, suppressionService);

        // By default, active lease renewals succeed unless specifically tested for failure
        when(outboxRepository.renewLease(any(), anyString(), any(OffsetDateTime.class))).thenReturn(1);
    }

    @Test
    @DisplayName("1. Live worker exceeding 300 seconds renews lease to prevent concurrent steal")
    void testLiveWorkerExceeding300SecondsRenewsLease() {
        UUID jobId = UUID.randomUUID();

        // Worker 1 owns the lock and successfully renews lease
        when(outboxRepository.renewLease(eq(jobId), eq("worker-alpha"), any(OffsetDateTime.class))).thenReturn(1);

        boolean renewed = worker1Service.renewLease(jobId);

        assertTrue(renewed, "Live worker must be able to renew its lease before expiry");
        verify(outboxRepository).renewLease(eq(jobId), eq("worker-alpha"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("2. Two workers competing for the same job - second worker skips row")
    void testTwoWorkersCompetingForSameJob() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_race", "citizen@example.com", "Subject", "WELCOME", "{}");
        job.setId(jobId);

        // Worker 1 successfully claims the job
        when(outboxRepository.claimJobIds(any(), any(), eq(25))).thenReturn(List.of(jobId));
        when(outboxRepository.findAllById(List.of(jobId))).thenReturn(List.of(job));

        List<EmailOutbox> worker1Batch = worker1Service.claimBatch(25);
        assertEquals(1, worker1Batch.size());
        verify(outboxRepository).lockJobs(eq(List.of(jobId)), eq("worker-alpha"), any(OffsetDateTime.class));

        // Worker 2 attempts claim concurrently; FOR UPDATE SKIP LOCKED returns empty list
        when(outboxRepository.claimJobIds(any(), any(), eq(25))).thenReturn(Collections.emptyList());

        List<EmailOutbox> worker2Batch = worker2Service.claimBatch(25);
        assertTrue(worker2Batch.isEmpty(), "Worker 2 must skip rows already claimed by Worker 1");
    }

    @Test
    @DisplayName("3. Stale worker attempting settlement is fenced out when lease was stolen by another worker")
    void testStaleWorkerAttemptingSettlementFencedOut() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_stale", "citizen@example.com", "Subject", "WELCOME", "{}");
        job.setId(jobId);

        // Before dispatch, worker 1 was recognized as owner
        when(outboxRepository.isWorkerLockOwner(eq(jobId), eq("worker-alpha"))).thenReturn(true);
        when(resendEmailService.buildWelcomeHtml(any())).thenReturn("<p>Welcome</p>");
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_w1", 200, null, false));

        // But during HTTP transmission, lease expired and Worker 2 stole the lock
        // Therefore, settleSuccess with worker-alpha returns 0 rows updated (fenced out)
        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_w1"), any(OffsetDateTime.class))).thenReturn(0);

        worker1Service.processJob(job);

        // Settle success was invoked with worker-alpha identity, fencing out stale worker
        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_w1"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("4. Confirmed dead worker recovery - surviving worker claims expired lease")
    void testConfirmedDeadWorkerRecovery() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox recoveredJob = new EmailOutbox("idem_dead", "citizen@example.com", "Subject", "WELCOME", "{}");
        recoveredJob.setId(jobId);
        recoveredJob.setStatus("PROCESSING");
        recoveredJob.setLockedBy("worker-dead");
        recoveredJob.setLockedAt(OffsetDateTime.now().minusSeconds(400)); // expired lease (> 300s)

        // Worker 2 claims expired processing lease
        when(outboxRepository.claimJobIds(any(), any(), eq(25))).thenReturn(List.of(jobId));
        when(outboxRepository.findAllById(List.of(jobId))).thenReturn(List.of(recoveredJob));
        when(outboxRepository.isWorkerLockOwner(eq(jobId), eq("worker-beta"))).thenReturn(true);
        when(resendEmailService.buildWelcomeHtml(any())).thenReturn("<p>Welcome</p>");
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_recov_123", 200, null, false));
        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-beta"), eq("resend_recov_123"), any(OffsetDateTime.class))).thenReturn(1);

        List<EmailOutbox> batch = worker2Service.claimBatch(25);
        assertEquals(1, batch.size());
        verify(outboxRepository).lockJobs(eq(List.of(jobId)), eq("worker-beta"), any(OffsetDateTime.class));

        worker2Service.processJob(batch.get(0));
        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-beta"), eq("resend_recov_123"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("5. Worker crash during batch processing - uncompleted jobs recovered on next cycle")
    void testWorkerCrashDuringBatchProcessing() {
        UUID job1Id = UUID.randomUUID();
        UUID job2Id = UUID.randomUUID();

        // Worker 1 claimed 2 jobs but crashed after processing only job 1
        EmailOutbox job1 = new EmailOutbox("idem_b1", "u1@example.com", "S1", "WELCOME", "{}");
        job1.setId(job1Id);
        EmailOutbox job2 = new EmailOutbox("idem_b2", "u2@example.com", "S2", "WELCOME", "{}");
        job2.setId(job2Id);

        when(outboxRepository.claimJobIds(any(), any(), eq(25))).thenReturn(List.of(job1Id, job2Id));
        when(outboxRepository.findAllById(List.of(job1Id, job2Id))).thenReturn(List.of(job1, job2));
        when(outboxRepository.isWorkerLockOwner(eq(job1Id), eq("worker-alpha"))).thenReturn(true);
        when(resendEmailService.buildWelcomeHtml(any())).thenReturn("<p>Welcome</p>");
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_b1", 200, null, false));
        when(outboxRepository.settleSuccess(eq(job1Id), eq("worker-alpha"), eq("resend_b1"), any(OffsetDateTime.class))).thenReturn(1);

        List<EmailOutbox> claimed = worker1Service.claimBatch(25);
        assertEquals(2, claimed.size());

        // Worker 1 processes job 1
        worker1Service.processJob(claimed.get(0));
        verify(outboxRepository).settleSuccess(eq(job1Id), eq("worker-alpha"), eq("resend_b1"), any(OffsetDateTime.class));

        // Worker 1 crashes! job 2 was locked but never processed.
        // Worker 2 runs claim cycle after lease expiry and recovers job 2
        when(outboxRepository.claimJobIds(any(), any(), eq(25))).thenReturn(List.of(job2Id));
        when(outboxRepository.findAllById(List.of(job2Id))).thenReturn(List.of(job2));
        when(outboxRepository.isWorkerLockOwner(eq(job2Id), eq("worker-beta"))).thenReturn(true);
        when(outboxRepository.settleSuccess(eq(job2Id), eq("worker-beta"), eq("resend_b2"), any(OffsetDateTime.class))).thenReturn(1);
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_b2", 200, null, false));

        List<EmailOutbox> recoveredBatch = worker2Service.claimBatch(25);
        assertEquals(1, recoveredBatch.size());
        worker2Service.processJob(recoveredBatch.get(0));
        verify(outboxRepository).settleSuccess(eq(job2Id), eq("worker-beta"), eq("resend_b2"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("6. Provider acceptance followed by JVM crash before settlement reconciled by inbound webhook")
    void testProviderAcceptanceFollowedByJvmCrashReconciledByWebhook() {
        UUID jobId = UUID.randomUUID();
        ResendWebhookEventRepository eventRepository = mock(ResendWebhookEventRepository.class);
        ResendWebhookController webhookController = new ResendWebhookController(
                outboxRepository, eventRepository, suppressionService, null, true);

        // Sequence:
        // 1. Worker transmitted to Resend and Resend accepted with message ID "resend_crash_999"
        // 2. JVM crashed before outboxRepository.settleSuccess executed.
        // 3. Resend fires webhook email.delivered with outbox_id in tags and email_id in data.
        String webhookPayload = String.format("""
            {
              "type": "email.delivered",
              "data": {
                "email_id": "resend_crash_999",
                "tags": [
                  {"name": "outbox_id", "value": "%s"}
                ]
              }
            }
            """, jobId);

        // Dual-path correlation: provider_message_id is not yet in DB, so fallback to updateStatusById succeeds
        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_crash_999"), eq("DELIVERED"), any())).thenReturn(0);
        when(outboxRepository.updateStatusById(eq(jobId), eq("resend_crash_999"), eq("DELIVERED"), any())).thenReturn(1);

        webhookController.handleResendWebhook(webhookPayload, null, null, null);

        // Proves outbox record was reconciled to DELIVERED and provider ID was backfilled
        verify(outboxRepository).updateStatusById(eq(jobId), eq("resend_crash_999"), eq("DELIVERED"), any(OffsetDateTime.class));

        // When a worker subsequently checks claimable jobs, DELIVERED rows are excluded by SQL WHERE clause
        // ensuring zero duplicate transmission after a crash.
    }

    @Test
    @DisplayName("7. Null or blank worker ID rejected by service during settlement")
    void testNullOrBlankWorkerIdRejected() {
        EmailOutboxService unconfiguredWorker = new EmailOutboxService(null, outboxRepository, resendEmailService, encryptionHelper, suppressionService);
        UUID jobId = UUID.randomUUID();
        ResendEmailService.ResendDispatchResult successResult = new ResendEmailService.ResendDispatchResult(true, "resend_123", 200, null, false);

        assertThrows(IllegalArgumentException.class, () ->
            unconfiguredWorker.settleJob(jobId, 0, successResult),
            "Settlement must throw IllegalArgumentException if worker identity is null"
        );
        verifyNoInteractions(outboxRepository);
    }

    @Test
    @DisplayName("8. Correct worker settlement succeeds")
    void testCorrectWorkerSettlementSucceeds() {
        UUID jobId = UUID.randomUUID();
        ResendEmailService.ResendDispatchResult successResult = new ResendEmailService.ResendDispatchResult(true, "resend_valid_123", 200, null, false);

        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_valid_123"), any(OffsetDateTime.class))).thenReturn(1);

        assertDoesNotThrow(() -> worker1Service.settleJob(jobId, 0, successResult));
        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_valid_123"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("9. Incorrect worker cannot settle job owned by another worker (0 rows updated)")
    void testIncorrectWorkerCannotSettleJob() {
        UUID jobId = UUID.randomUUID();
        ResendEmailService.ResendDispatchResult successResult = new ResendEmailService.ResendDispatchResult(true, "resend_hijack", 200, null, false);

        // Worker 2 attempts settlement on a job owned by Worker 1; repository returns 0 because locked_by does not match
        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-beta"), eq("resend_hijack"), any(OffsetDateTime.class))).thenReturn(0);

        worker2Service.settleJob(jobId, 0, successResult);
        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-beta"), eq("resend_hijack"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("10. Lease renewal by non-owner fails and returns false")
    void testLeaseRenewalByNonOwnerFails() {
        UUID jobId = UUID.randomUUID();

        // Worker 2 attempts to renew lease on job locked by Worker 1; repository returns 0
        when(outboxRepository.renewLease(eq(jobId), eq("worker-beta"), any(OffsetDateTime.class))).thenReturn(0);

        boolean renewed = worker2Service.renewLease(jobId);
        assertFalse(renewed, "Non-owner worker must fail lease renewal");
        verify(outboxRepository).renewLease(eq(jobId), eq("worker-beta"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("11. Long-running job heartbeat renewal before lease expiry prevents reclaim")
    void testLongRunningJobHeartbeatRenewalBeforeExpiry() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_long", "citizen@example.com", "Subject", "WELCOME", "{}");
        job.setId(jobId);

        // 1. Initial dispatch invokes automatic heartbeat renewLease before external call
        when(outboxRepository.renewLease(eq(jobId), eq("worker-alpha"), any(OffsetDateTime.class))).thenReturn(1);
        when(resendEmailService.buildWelcomeHtml(any())).thenReturn("<p>Welcome</p>");
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_long_1", 200, null, false));
        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_long_1"), any(OffsetDateTime.class))).thenReturn(1);

        worker1Service.processJob(job);

        // Verifies heartbeat renewal was called during processJob
        verify(outboxRepository).renewLease(eq(jobId), eq("worker-alpha"), any(OffsetDateTime.class));
        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_long_1"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("12. Continuous periodic heartbeat extends lease during long-running HTTP request (> 300s simulation)")
    void testContinuousHeartbeatRenewsLeaseDuringLongRunningRequest() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_continuous", "slow_client@example.com", "Subject", "WELCOME", "{}");
        job.setId(jobId);

        // Configure fast heartbeat interval (40ms) to simulate 60s heartbeats over a 300s window
        worker1Service.setHeartbeatIntervalMs(40);

        when(outboxRepository.renewLease(eq(jobId), eq("worker-alpha"), any(OffsetDateTime.class))).thenReturn(1);
        when(resendEmailService.buildWelcomeHtml(any())).thenReturn("<p>Welcome</p>");
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    Thread.sleep(120); // Deliberate delay to allow multiple periodic heartbeats
                    return new ResendEmailService.ResendDispatchResult(true, "resend_long_success", 200, null, false);
                });
        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_long_success"), any(OffsetDateTime.class))).thenReturn(1);

        worker1Service.processJob(job);

        // Pre-dispatch renewal + at least 2 periodic heartbeats during 120ms delay
        verify(outboxRepository, atLeast(3)).renewLease(eq(jobId), eq("worker-alpha"), any(OffsetDateTime.class));
        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_long_success"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("13. Continuous heartbeat stops and settlement is aborted when lease is lost to competing worker")
    void testContinuousHeartbeatStopsWhenLeaseLostToCompetitor() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_lost_lease", "citizen@example.com", "Subject", "WELCOME", "{}");
        job.setId(jobId);

        worker1Service.setHeartbeatIntervalMs(30);

        // First call (pre-dispatch) succeeds; subsequent periodic heartbeat returns 0 (lease stolen)
        when(outboxRepository.renewLease(eq(jobId), eq("worker-alpha"), any(OffsetDateTime.class)))
                .thenReturn(1) // pre-dispatch check succeeds
                .thenReturn(0); // periodic heartbeat fails because competitor took lease

        when(resendEmailService.buildWelcomeHtml(any())).thenReturn("<p>Welcome</p>");
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    Thread.sleep(80); // Wait for periodic heartbeat to fire and detect stolen lease
                    return new ResendEmailService.ResendDispatchResult(true, "resend_stolen", 200, null, false);
                });

        worker1Service.processJob(job);

        // Worker 1 detected lost lease during HTTP transit: settlement must NOT be invoked
        verify(outboxRepository, never()).settleSuccess(eq(jobId), eq("worker-alpha"), anyString(), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("14. Competing worker safely claims and settles job after heartbeat failure of stale worker")
    void testCompetingWorkerClaimsAndSettlesAfterHeartbeatFailure() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox recoveredJob = new EmailOutbox("idem_compete", "user@example.com", "Subject", "WELCOME", "{}");
        recoveredJob.setId(jobId);

        // Worker 2 claims the expired row
        when(outboxRepository.renewLease(eq(jobId), eq("worker-beta"), any(OffsetDateTime.class))).thenReturn(1);
        when(resendEmailService.buildWelcomeHtml(any())).thenReturn("<p>Welcome</p>");
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_beta_win", 200, null, false));
        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-beta"), eq("resend_beta_win"), any(OffsetDateTime.class))).thenReturn(1);

        worker2Service.processJob(recoveredJob);

        // Worker 2 successfully settled
        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-beta"), eq("resend_beta_win"), any(OffsetDateTime.class));

        // Stale Worker 1 attempting settlement on the same row matches 0 rows in SQL
        when(outboxRepository.settleSuccess(eq(jobId), eq("worker-alpha"), anyString(), any(OffsetDateTime.class))).thenReturn(0);
        ResendEmailService.ResendDispatchResult staleResult = new ResendEmailService.ResendDispatchResult(true, "resend_alpha_stale", 200, null, false);
        worker1Service.settleJob(jobId, 0, staleResult);

        verify(outboxRepository).settleSuccess(eq(jobId), eq("worker-alpha"), eq("resend_alpha_stale"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("15. Heartbeat scheduler shutdown cleanly terminates background executor")
    void testHeartbeatSchedulerShutdown() {
        assertNotNull(worker1Service.getHeartbeatScheduler());
        assertFalse(worker1Service.getHeartbeatScheduler().isShutdown());

        worker1Service.shutdown();
        assertTrue(worker1Service.getHeartbeatScheduler().isShutdown(), "Shutdown must terminate the heartbeat executor");
    }
}
