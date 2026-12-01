package com.civicfix.mail;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ResendWebhookControllerTest {

    private EmailOutboxRepository outboxRepository;
    private ResendWebhookEventRepository eventRepository;
    private SuppressionService suppressionService;
    private ResendWebhookController controller;

    @BeforeEach
    void setUp() {
        outboxRepository = mock(EmailOutboxRepository.class);
        eventRepository = mock(ResendWebhookEventRepository.class);
        suppressionService = mock(SuppressionService.class);
        // Using null webhook secret with allowUnverifiedInDev=true for testing logic
        controller = new ResendWebhookController(outboxRepository, eventRepository, suppressionService, null, true);
    }

    @Test
    @DisplayName("Webhook updates outbox status to DELIVERED on email.delivered event")
    void testDeliveredEventUpdatesStatus() {
        String payload = """
            {
              "type": "email.delivered",
              "created_at": "2026-11-23T04:00:00.000Z",
              "data": {
                "email_id": "resend_msg_789",
                "from": "notifications@civicfix.org",
                "to": ["citizen@example.com"],
                "subject": "Status Update"
              }
            }
            """;

        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_msg_789"), eq("DELIVERED"), any())).thenReturn(1);

        ResponseEntity<?> response = controller.handleResendWebhook(payload, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(outboxRepository).updateStatusByProviderMessageId(eq("resend_msg_789"), eq("DELIVERED"), any(OffsetDateTime.class));
        verify(eventRepository).save(any(ResendWebhookEvent.class));
    }

    @Test
    @DisplayName("Webhook updates outbox status to BOUNCED and records recipient suppression on email.bounced event")
    void testBouncedEventUpdatesStatusAndSuppresses() {
        String payload = """
            {
              "type": "email.bounced",
              "created_at": "2026-11-23T04:00:00.000Z",
              "data": {
                "email_id": "resend_msg_bounce_123",
                "to": ["bounced@example.com"]
              }
            }
            """;

        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_msg_bounce_123"), eq("BOUNCED"), any())).thenReturn(1);

        ResponseEntity<?> response = controller.handleResendWebhook(payload, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(outboxRepository).updateStatusByProviderMessageId(eq("resend_msg_bounce_123"), eq("BOUNCED"), any(OffsetDateTime.class));
        verify(suppressionService).recordSuppression(eq("bounced@example.com"), eq("BOUNCE"), isNull(), eq("resend_msg_bounce_123"));
    }

    @Test
    @DisplayName("Webhook updates outbox status to COMPLAINED (isolated from bounce) and records suppression on email.complained")
    void testComplainedEventUpdatesStatusToComplained() {
        String payload = """
            {
              "type": "email.complained",
              "created_at": "2026-11-23T04:00:00.000Z",
              "data": {
                "email_id": "resend_msg_complaint_999",
                "to": ["angry_user@example.com"]
              }
            }
            """;

        when(outboxRepository.updateStatusByProviderMessageId(eq("resend_msg_complaint_999"), eq("COMPLAINED"), any())).thenReturn(1);

        ResponseEntity<?> response = controller.handleResendWebhook(payload, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(outboxRepository).updateStatusByProviderMessageId(eq("resend_msg_complaint_999"), eq("COMPLAINED"), any(OffsetDateTime.class));
        verify(suppressionService).recordSuppression(eq("angry_user@example.com"), eq("COMPLAINT"), isNull(), eq("resend_msg_complaint_999"));
    }

    @Test
    @DisplayName("Webhook email.sent backfills provider message ID if missing locally")
    void testSentEventBackfillsProviderId() {
        UUID outboxId = UUID.randomUUID();
        String payload = String.format("""
            {
              "type": "email.sent",
              "data": {
                "id": "resend_msg_sent_111",
                "tags": {
                  "outbox_id": "%s"
                }
              }
            }
            """, outboxId);

        when(outboxRepository.updateStatusById(eq(outboxId), eq("resend_msg_sent_111"), eq("ACCEPTED"), any())).thenReturn(1);

        ResponseEntity<?> response = controller.handleResendWebhook(payload, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(outboxRepository).updateStatusById(eq(outboxId), eq("resend_msg_sent_111"), eq("ACCEPTED"), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("Webhook email.delivery_delayed is logged informatively without status mutation")
    void testDeliveryDelayedIsInformational() {
        String payload = """
            {
              "type": "email.delivery_delayed",
              "data": {
                "email_id": "resend_delayed_222"
              }
            }
            """;

        ResponseEntity<?> response = controller.handleResendWebhook(payload, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(outboxRepository, never()).updateStatusByProviderMessageId(anyString(), anyString(), any());
        verify(outboxRepository, never()).updateStatusById(any(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("Webhook rejects missing Svix signature headers when secret is configured")
    void testMissingSvixHeadersRejectedWhenSecretConfigured() {
        ResendWebhookController secureController = new ResendWebhookController(
                outboxRepository, eventRepository, suppressionService, "whsec_test_secret_12345678901234567890123456789012", false);
        String payload = "{\"type\": \"email.delivered\"}";

        ResponseEntity<?> response = secureController.handleResendWebhook(payload, null, null, null);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        verify(outboxRepository, never()).updateStatusByProviderMessageId(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("Webhook fails closed (401) when secret is unconfigured and dev mode is false")
    void testFailClosedWhenSecretMissingAndDevModeDisabled() {
        ResendWebhookController secureController = new ResendWebhookController(
                outboxRepository, eventRepository, suppressionService, "", false);
        String payload = "{\"type\": \"email.delivered\"}";

        ResponseEntity<?> response = secureController.handleResendWebhook(payload, "svix_1", "123", "sig");

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        verify(outboxRepository, never()).updateStatusByProviderMessageId(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("Duplicate svix-id is acknowledged with 200 OK without reprocessing")
    void testDuplicateSvixIdAcknowledgedImmediately() {
        when(eventRepository.existsBySvixId("svix_dup_99")).thenReturn(true);
        String payload = "{\"type\": \"email.delivered\"}";

        ResponseEntity<?> response = controller.handleResendWebhook(payload, "svix_dup_99", "123", "sig");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertNotNull(body);
        assertEquals(true, body.get("duplicate"));
        verify(outboxRepository, never()).updateStatusByProviderMessageId(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("Dual-path correlation falls back to outbox_id when provider_message_id is not found")
    void testDualPathCorrelationFallsBackToOutboxId() {
        UUID outboxId = UUID.randomUUID();
        String payload = String.format("""
            {
              "type": "email.delivered",
              "data": {
                "email_id": "unmatched_provider_id",
                "tags": [
                  {"name": "outbox_id", "value": "%s"}
                ]
              }
            }
            """, outboxId);

        // Provider ID update finds 0 rows
        when(outboxRepository.updateStatusByProviderMessageId(eq("unmatched_provider_id"), eq("DELIVERED"), any())).thenReturn(0);
        // Fallback outbox ID update finds 1 row
        when(outboxRepository.updateStatusById(eq(outboxId), eq("unmatched_provider_id"), eq("DELIVERED"), any())).thenReturn(1);

        ResponseEntity<?> response = controller.handleResendWebhook(payload, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(outboxRepository).updateStatusByProviderMessageId(eq("unmatched_provider_id"), eq("DELIVERED"), any());
        verify(outboxRepository).updateStatusById(eq(outboxId), eq("unmatched_provider_id"), eq("DELIVERED"), any());
    }

    @Test
    @DisplayName("Polymorphic parser extracts tags correctly from both Object and Array JSON structures")
    void testPolymorphicTagParsing() throws Exception {
        ObjectMapper mapper = new ObjectMapper();

        // 1. Map/Object JSON
        String jsonObject = "{\"outbox_id\": \"uuid-123\", \"email_type\": \"WELCOME\"}";
        Map<String, String> tagsFromObject = ResendWebhookController.parseTags(mapper.readTree(jsonObject));
        assertEquals("uuid-123", tagsFromObject.get("outbox_id"));
        assertEquals("WELCOME", tagsFromObject.get("email_type"));

        // 2. Array of objects
        String jsonArray = "[{\"name\": \"outbox_id\", \"value\": \"uuid-456\"}, {\"name\": \"email_type\", \"value\": \"PASSWORD_RESET\"}]";
        Map<String, String> tagsFromArray = ResendWebhookController.parseTags(mapper.readTree(jsonArray));
        assertEquals("uuid-456", tagsFromArray.get("outbox_id"));
        assertEquals("PASSWORD_RESET", tagsFromArray.get("email_type"));
    }
}
