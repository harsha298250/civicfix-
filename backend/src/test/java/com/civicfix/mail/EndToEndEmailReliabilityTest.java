package com.civicfix.mail;

import com.civicfix.auth.AuthService;
import com.civicfix.auth.dto.ForgotPasswordRequest;
import com.civicfix.auth.dto.RegisterCitizenRequest;
import com.civicfix.user.Role;
import com.civicfix.user.RoleName;
import com.civicfix.user.User;
import com.civicfix.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Task 2: End-to-End Email Reliability Test Suite (20 Acceptance Scenarios)")
class EndToEndEmailReliabilityTest {

    private EmailOutboxRepository outboxRepository;
    private ResendEmailService resendEmailService;
    private AesGcmEncryptionHelper encryptionHelper;
    private SuppressionService suppressionService;
    private SuppressedRecipientRepository suppressionRepo;
    private ResendWebhookEventRepository eventRepo;
    private EmailOutboxService outboxService;
    private ResendWebhookController webhookController;

    private static final String DEV_AES_KEY = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @BeforeEach
    void setUp() {
        outboxRepository = mock(EmailOutboxRepository.class);
        resendEmailService = mock(ResendEmailService.class);
        suppressionRepo = mock(SuppressedRecipientRepository.class);
        eventRepo = mock(ResendWebhookEventRepository.class);
        encryptionHelper = new AesGcmEncryptionHelper(DEV_AES_KEY);

        suppressionService = new SuppressionService(suppressionRepo);
        outboxService = new EmailOutboxService("worker-test", outboxRepository, resendEmailService, encryptionHelper, suppressionService);
        webhookController = new ResendWebhookController(outboxRepository, eventRepo, suppressionService, null, true);

        when(outboxRepository.renewLease(any(), any(), any())).thenReturn(1);
        when(outboxRepository.isWorkerLockOwner(any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("1. Registration verification email creation enqueues outbox record")
    void test1_RegistrationVerificationEmailCreation() {
        UserRepository userRepo = mock(UserRepository.class);
        com.civicfix.user.RoleRepository roleRepo = mock(com.civicfix.user.RoleRepository.class);
        com.civicfix.auth.EmailVerificationTokenRepository tokenRepo = mock(com.civicfix.auth.EmailVerificationTokenRepository.class);
        com.civicfix.audit.AuditService auditService = mock(com.civicfix.audit.AuditService.class);

        when(userRepo.existsByEmailIgnoreCase(anyString())).thenReturn(false);
        when(roleRepo.findByName(RoleName.CITIZEN)).thenReturn(Optional.of(new Role(RoleName.CITIZEN)));
        when(userRepo.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });
        when(tokenRepo.save(any())).thenAnswer(inv -> {
            com.civicfix.auth.EmailVerificationToken t = inv.getArgument(0);
            t.setId(UUID.randomUUID());
            return t;
        });
        when(outboxRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(outboxRepository.save(any(EmailOutbox.class))).thenAnswer(inv -> inv.getArgument(0));

        org.springframework.security.crypto.password.PasswordEncoder encoder = mock(org.springframework.security.crypto.password.PasswordEncoder.class);
        when(encoder.encode(any())).thenReturn("hashed_pw");

        AuthService authService = new AuthService(
                userRepo, roleRepo, encoder, null, auditService, null, null, null,
                null, outboxService, null, tokenRepo, null
        );

        RegisterCitizenRequest req = new RegisterCitizenRequest();
        req.setName("Jane Doe");
        req.setEmail("jane.doe@example.com");
        req.setPassword("Password#123");
        req.setPhone("1234567890");
        req.setWard("Ward 1");

        authService.registerCitizen(req, "127.0.0.1");

        ArgumentCaptor<EmailOutbox> captor = ArgumentCaptor.forClass(EmailOutbox.class);
        verify(outboxRepository).save(captor.capture());
        EmailOutbox outbox = captor.getValue();

        assertEquals("EMAIL_VERIFICATION", outbox.getEmailType());
        assertEquals("jane.doe@example.com", outbox.getRecipientEmail());
        assertEquals("PENDING", outbox.getStatus());
        assertTrue(outbox.getIdempotencyKey().startsWith("verify_"));
    }

    @Test
    @DisplayName("2. Password-reset email creation enqueues outbox record")
    void test2_PasswordResetEmailCreation() {
        UserRepository userRepo = mock(UserRepository.class);
        com.civicfix.auth.PasswordResetTokenRepository tokenRepo = mock(com.civicfix.auth.PasswordResetTokenRepository.class);
        com.civicfix.audit.AuditService auditService = mock(com.civicfix.audit.AuditService.class);

        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("citizen.reset@example.com");
        user.setFullName("Citizen Reset");
        user.setAccountStatus("ACTIVE");

        when(userRepo.findByEmailIgnoreCaseWithLock("citizen.reset@example.com")).thenReturn(Optional.of(user));
        when(tokenRepo.countRecentTokensForUser(eq(user), any())).thenReturn(0L);
        when(tokenRepo.save(any())).thenAnswer(inv -> {
            com.civicfix.auth.PasswordResetToken t = inv.getArgument(0);
            t.setId(UUID.randomUUID());
            return t;
        });
        when(outboxRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(outboxRepository.save(any(EmailOutbox.class))).thenAnswer(inv -> inv.getArgument(0));

        com.civicfix.mail.EmailService emailService = mock(com.civicfix.mail.EmailService.class);
        AuthService authService = new AuthService(
                userRepo, null, null, null, auditService, null, null, tokenRepo,
                emailService, outboxService, null, null, null
        );

        authService.requestPasswordReset(new ForgotPasswordRequest("citizen.reset@example.com"), "127.0.0.1");

        ArgumentCaptor<EmailOutbox> captor = ArgumentCaptor.forClass(EmailOutbox.class);
        verify(outboxRepository).save(captor.capture());
        EmailOutbox outbox = captor.getValue();

        assertEquals("PASSWORD_RESET", outbox.getEmailType());
        assertEquals("citizen.reset@example.com", outbox.getRecipientEmail());
        assertEquals("PENDING", outbox.getStatus());
        assertTrue(outbox.getIdempotencyKey().startsWith("pwd_reset_"));
    }

    @Test
    @DisplayName("3. Correct recipient and template selection")
    void test3_CorrectRecipientAndTemplateSelection() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_tpl", "alice@example.com", "Verify Email", "EMAIL_VERIFICATION", "{\"name\":\"Alice\",\"verificationUrl\":\"https://civicfix.org/v\"}");
        job.setId(jobId);

        when(resendEmailService.buildEmailVerificationHtml("Alice", "https://civicfix.org/v")).thenReturn("<p>Verify</p>");
        when(resendEmailService.sendEmailWithDetails(eq("alice@example.com"), eq("Verify Email"), anyString(), eq("idem_tpl"), anyMap()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_tpl_1", 200, null, false));
        when(outboxRepository.settleSuccess(eq(jobId), anyString(), eq("resend_tpl_1"), any())).thenReturn(1);

        outboxService.processJob(job);

        verify(resendEmailService).buildEmailVerificationHtml("Alice", "https://civicfix.org/v");
        verify(resendEmailService).sendEmailWithDetails(eq("alice@example.com"), eq("Verify Email"), eq("<p>Verify</p>"), eq("idem_tpl"), anyMap());
    }

    @Test
    @DisplayName("4. Correct outbox persistence with encrypted tokens")
    void test4_CorrectOutboxPersistenceEncrypted() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("resetUrl", "https://civicfix.org/reset?token=top_secret_token");

        when(outboxRepository.findByIdempotencyKey("idem_persist")).thenReturn(Optional.empty());
        when(outboxRepository.save(any(EmailOutbox.class))).thenAnswer(inv -> inv.getArgument(0));

        EmailOutbox saved = outboxService.enqueueEmail("idem_persist", "sec@example.com", "Reset", "PASSWORD_RESET", payload);

        assertNotNull(saved);
        assertFalse(saved.getPayloadJson().contains("top_secret_token"), "Plaintext token must not be in payload");
        assertTrue(saved.getPayloadJson().contains("cf$v1$k1$"), "Payload must use versioned envelope");
    }

    @Test
    @DisplayName("5. Successful provider submission using mock settles as ACCEPTED")
    void test5_SuccessfulProviderSubmissionSettlesAccepted() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_ok", "bob@example.com", "Welcome", "WELCOME", "{}");
        job.setId(jobId);

        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_ok_123", 200, null, false));
        when(outboxRepository.settleSuccess(eq(jobId), anyString(), eq("resend_ok_123"), any())).thenReturn(1);

        outboxService.processJob(job);

        verify(outboxRepository).recordSubmission(eq(jobId), any(), any());
        verify(outboxRepository).settleSuccess(eq(jobId), eq(outboxService.getWorkerId()), eq("resend_ok_123"), any());
    }

    @Test
    @DisplayName("6. Temporary provider failure schedules exponential backoff and sets RETRYING")
    void test6_TemporaryProviderFailureRetries() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_temp", "bob@example.com", "Welcome", "WELCOME", "{}");
        job.setId(jobId);
        job.setAttempts(1);

        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(false, null, 503, "Service Unavailable", true));
        when(outboxRepository.settleRetryableFailure(eq(jobId), anyString(), any(), eq("Service Unavailable"), any())).thenReturn(1);

        outboxService.processJob(job);

        ArgumentCaptor<OffsetDateTime> retryCaptor = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(outboxRepository).settleRetryableFailure(eq(jobId), eq(outboxService.getWorkerId()), retryCaptor.capture(), eq("Service Unavailable"), any());
        assertTrue(retryCaptor.getValue().isAfter(OffsetDateTime.now().plusSeconds(50)));
    }

    @Test
    @DisplayName("7. Permanent provider failure sets FAILED without retry")
    void test7_PermanentProviderFailureNoRetry() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox job = new EmailOutbox("idem_perm", "invalid_email", "Welcome", "WELCOME", "{}");
        job.setId(jobId);

        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(false, null, 422, "Domain not verified", false));
        when(outboxRepository.settlePermanentFailure(eq(jobId), anyString(), eq("Domain not verified"), any())).thenReturn(1);

        outboxService.processJob(job);

        verify(outboxRepository).settlePermanentFailure(eq(jobId), eq(outboxService.getWorkerId()), eq("Domain not verified"), any());
        verify(outboxRepository, never()).settleRetryableFailure(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("8. Invalid or missing encryption key fails fast at startup")
    void test8_InvalidOrMissingKeyFailsFast() {
        assertThrows(IllegalStateException.class, () -> new AesGcmEncryptionHelper("k1", "", false));
        assertThrows(IllegalStateException.class, () -> new AesGcmEncryptionHelper("k1", (String) null, false));
        assertThrows(IllegalStateException.class, () -> new AesGcmEncryptionHelper("k1", "tooshortkey", false));
    }

    @Test
    @DisplayName("9. Duplicate idempotency-key request returns existing record")
    void test9_DuplicateIdempotencyKeyDeduplicated() {
        EmailOutbox existing = new EmailOutbox("idem_dup", "user@example.com", "Title", "WELCOME", "{}");
        when(outboxRepository.findByIdempotencyKey("idem_dup")).thenReturn(Optional.of(existing));

        EmailOutbox result = outboxService.enqueueEmail("idem_dup", "user@example.com", "Title", "WELCOME", Map.of());

        assertEquals(existing, result);
        verify(outboxRepository, never()).save(any());
    }

    @Test
    @DisplayName("10. Suppressed recipient rejection drops dispatch immediately as FAILED")
    void test10_SuppressedRecipientRejected() {
        when(suppressionRepo.existsByEmailNormalized("suppressed@example.com")).thenReturn(true);

        when(outboxRepository.findByIdempotencyKey("idem_sup")).thenReturn(Optional.empty());
        when(outboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        EmailOutbox enqueued = outboxService.enqueueEmail("idem_sup", "suppressed@example.com", "Title", "WELCOME", Map.of());

        assertEquals("FAILED", enqueued.getStatus());
        assertTrue(enqueued.getLastError().contains("suppressed"));
        verify(resendEmailService, never()).sendEmailWithDetails(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("11. Bounce processing adds recipient to suppression table and marks BOUNCED")
    void test11_BounceProcessingSuppressesRecipient() {
        String payload = """
            {
              "type": "email.bounced",
              "data": {
                "email_id": "resend_bounce_1",
                "to": ["bounced_user@example.com"]
              }
            }
            """;
        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_bounce_1"), eq("BOUNCED"), any())).thenReturn(1);

        webhookController.handleResendWebhook(payload, null, null, null);

        verify(outboxRepository).updateStatusByProviderMessageId(eq("resend_bounce_1"), eq("BOUNCED"), any());
        verify(suppressionRepo).save(argThat(s -> s.getEmailNormalized().equals("bounced_user@example.com") && s.getReason().equals("BOUNCE")));
    }

    @Test
    @DisplayName("12. Complaint processing adds recipient to suppression table and marks COMPLAINED")
    void test12_ComplaintProcessingSuppressesRecipient() {
        String payload = """
            {
              "type": "email.complained",
              "data": {
                "email_id": "resend_complaint_1",
                "to": ["complaining_user@example.com"]
              }
            }
            """;
        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_complaint_1"), eq("COMPLAINED"), any())).thenReturn(1);

        webhookController.handleResendWebhook(payload, null, null, null);

        verify(outboxRepository).updateStatusByProviderMessageId(eq("resend_complaint_1"), eq("COMPLAINED"), any());
        verify(suppressionRepo).save(argThat(s -> s.getEmailNormalized().equals("complaining_user@example.com") && s.getReason().equals("COMPLAINT")));
    }

    @Test
    @DisplayName("13. Delivered event processing updates outbox to DELIVERED")
    void test13_DeliveredEventProcessing() {
        String payload = """
            {
              "type": "email.delivered",
              "data": {
                "email_id": "resend_deliv_1"
              }
            }
            """;
        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_deliv_1"), eq("DELIVERED"), any())).thenReturn(1);

        webhookController.handleResendWebhook(payload, null, null, null);

        verify(outboxRepository).updateStatusByProviderMessageId(eq("resend_deliv_1"), eq("DELIVERED"), any());
    }

    @Test
    @DisplayName("14. Duplicate webhook delivery acknowledged with 200 OK without re-processing")
    void test14_DuplicateWebhookDelivery() {
        String payload = "{\"type\":\"email.delivered\",\"data\":{\"email_id\":\"resend_dup\"}}";
        when(eventRepo.existsBySvixId("svix_dup_123")).thenReturn(true);

        org.springframework.http.ResponseEntity<?> response =
                webhookController.handleResendWebhook(payload, "svix_dup_123", "123456", "v1,signature");

        assertEquals(200, response.getStatusCode().value());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertNotNull(body);
        assertTrue((Boolean) body.get("duplicate"));
        verify(outboxRepository, never()).updateStatusByProviderMessageId(any(), any(), any());
    }

    @Test
    @DisplayName("15. Invalid webhook signature returns 401 Unauthorized")
    void test15_InvalidWebhookSignatureRejected() {
        ResendWebhookController strictController = new ResendWebhookController(
                outboxRepository, eventRepo, suppressionService, "whsec_dGVzdF9zZWNyZXRfMTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", false
        );

        String payload = "{\"type\":\"email.delivered\"}";
        org.springframework.http.ResponseEntity<?> response =
                strictController.handleResendWebhook(payload, "msg_id", "123", "v1,invalid_sig");

        assertEquals(401, response.getStatusCode().value());
        assertEquals("Invalid webhook signature", response.getBody());
    }

    @Test
    @DisplayName("16. Missing webhook secret in production fails closed with 401")
    void test16_MissingWebhookSecretFailsClosed() {
        ResendWebhookController strictController = new ResendWebhookController(
                outboxRepository, eventRepo, suppressionService, null, false
        );

        String payload = "{\"type\":\"email.delivered\"}";
        org.springframework.http.ResponseEntity<?> response =
                strictController.handleResendWebhook(payload, "msg_id", "123", "v1,sig");

        assertEquals(401, response.getStatusCode().value());
        assertEquals("Webhook signing secret is not configured", response.getBody());
    }

    @Test
    @DisplayName("17. Stale worker recovery: surviving worker claims expired lease")
    void test17_StaleWorkerRecovery() {
        UUID jobId = UUID.randomUUID();
        EmailOutbox expiredJob = new EmailOutbox("idem_stale_rec", "u@example.com", "Sub", "WELCOME", "{}");
        expiredJob.setId(jobId);
        expiredJob.setStatus("PROCESSING");
        expiredJob.setLockedBy("worker-crashed");
        expiredJob.setLockedAt(OffsetDateTime.now().minusSeconds(400));

        when(outboxRepository.claimJobIds(any(), any(), eq(25))).thenReturn(List.of(jobId));
        when(outboxRepository.findAllById(List.of(jobId))).thenReturn(List.of(expiredJob));
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_recov", 200, null, false));
        when(outboxRepository.settleSuccess(eq(jobId), anyString(), eq("resend_recov"), any())).thenReturn(1);

        List<EmailOutbox> claimed = outboxService.claimBatch(25);
        assertEquals(1, claimed.size());
        outboxService.processJob(claimed.get(0));

        verify(outboxRepository).lockJobs(eq(List.of(jobId)), eq(outboxService.getWorkerId()), any());
        verify(outboxRepository).settleSuccess(eq(jobId), eq(outboxService.getWorkerId()), eq("resend_recov"), any());
    }

    @Test
    @DisplayName("18. Worker crash during processing recovered on next scheduler cycle")
    void test18_WorkerCrashRecovery() {
        UUID uncompletedJobId = UUID.randomUUID();
        EmailOutbox uncompletedJob = new EmailOutbox("idem_crash", "crash@example.com", "Sub", "WELCOME", "{}");
        uncompletedJob.setId(uncompletedJobId);

        when(outboxRepository.claimJobIds(any(), any(), eq(25))).thenReturn(List.of(uncompletedJobId));
        when(outboxRepository.findAllById(List.of(uncompletedJobId))).thenReturn(List.of(uncompletedJob));
        when(resendEmailService.sendEmailWithDetails(any(), any(), any(), any(), any()))
                .thenReturn(new ResendEmailService.ResendDispatchResult(true, "resend_after_crash", 200, null, false));
        when(outboxRepository.settleSuccess(eq(uncompletedJobId), anyString(), eq("resend_after_crash"), any())).thenReturn(1);

        EmailOutboxService nextWorker = new EmailOutboxService("worker-survivor", outboxRepository, resendEmailService, encryptionHelper, suppressionService);
        List<EmailOutbox> batch = nextWorker.claimBatch(25);
        assertEquals(1, batch.size());
        nextWorker.processJob(batch.get(0));

        verify(outboxRepository).lockJobs(eq(List.of(uncompletedJobId)), eq("worker-survivor"), any());
        verify(outboxRepository).settleSuccess(eq(uncompletedJobId), eq("worker-survivor"), eq("resend_after_crash"), any());
    }

    @Test
    @DisplayName("19. Provider acceptance followed by local settlement failure reconciled by webhook")
    void test19_ProviderAcceptanceLocalFailureReconciledByWebhook() {
        UUID jobId = UUID.randomUUID();
        String payload = String.format("""
            {
              "type": "email.delivered",
              "data": {
                "email_id": "resend_crash_msg",
                "tags": [
                  {"name": "outbox_id", "value": "%s"}
                ]
              }
            }
            """, jobId);

        // Provider message ID is not in DB due to crash; fallback to outbox_id succeeds
        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_crash_msg"), eq("DELIVERED"), any())).thenReturn(0);
        when(outboxRepository.updateStatusById(eq(jobId), eq("resend_crash_msg"), eq("DELIVERED"), any())).thenReturn(1);

        webhookController.handleResendWebhook(payload, null, null, null);

        verify(outboxRepository).updateStatusById(eq(jobId), eq("resend_crash_msg"), eq("DELIVERED"), any());
    }

    @Test
    @DisplayName("20. Ambiguous submission beyond 24-hour idempotency boundary is failed, never retried blindly")
    void test20_AmbiguousSubmissionBeyond24HoursFailed() {
        when(outboxRepository.claimJobIds(any(), any(), anyInt())).thenReturn(Collections.emptyList());

        outboxService.claimBatch(25);

        // Verifies failStaleSubmittedLeases was called with cutoff 24 hours in the past
        ArgumentCaptor<OffsetDateTime> staleCaptor = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(outboxRepository).failStaleSubmittedLeases(staleCaptor.capture(), any());

        OffsetDateTime cutoff = staleCaptor.getValue();
        assertTrue(cutoff.isBefore(OffsetDateTime.now().minusHours(23)), "Stale cutoff must be ~24 hours in the past");
    }
}
