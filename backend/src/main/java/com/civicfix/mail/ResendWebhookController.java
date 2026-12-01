package com.civicfix.mail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svix.Webhook;
import com.svix.exceptions.WebhookVerificationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * ResendWebhookController
 *
 * Ingests inbound delivery webhooks from Resend with official Svix cryptographic
 * signature verification, updating transactional outbox delivery statuses in real-time.
 *
 * Features:
 * 1. Fail-closed Svix verification: rejects unverified requests unless dev mode is explicitly active.
 * 2. Durable deduplication via resend_webhook_events table keyed on svix-id.
 * 3. Polymorphic parsing of tags (handles JSON Object or Array of {name, value}).
 * 4. Dual-path correlation: correlates by provider_message_id first, falling back to outbox_id.
 * 5. Full event lifecycle: handles email.delivered, email.bounced, email.complained (isolated from bounce),
 *    email.sent (backfilling provider message ID), and email.delivery_delayed (informational).
 * 6. Forward terminal progression: prevents regressing DELIVERED, BOUNCED, or COMPLAINED statuses.
 * 7. Recipient suppression: automatically registers bounces and complaints in the suppression table.
 */
@RestController
@RequestMapping("/api/webhooks")
public class ResendWebhookController {

    private static final Logger log = LoggerFactory.getLogger(ResendWebhookController.class);

    private final EmailOutboxRepository outboxRepository;
    private final ResendWebhookEventRepository eventRepository;
    private final SuppressionService suppressionService;
    private final ObjectMapper objectMapper;

    @Value("${resend.webhook.signing-secret:${RESEND_WEBHOOK_SIGNING_SECRET:}}")
    private String webhookSecret;

    @Value("${resend.webhook.allow-unverified-in-dev:false}")
    private boolean allowUnverifiedInDev;

    @Autowired
    public ResendWebhookController(EmailOutboxRepository outboxRepository,
                                   @Autowired(required = false) ResendWebhookEventRepository eventRepository,
                                   @Autowired(required = false) SuppressionService suppressionService) {
        this.outboxRepository = outboxRepository;
        this.eventRepository = eventRepository;
        this.suppressionService = suppressionService;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Testing constructor allowing custom secret and dependency injection.
     */
    public ResendWebhookController(EmailOutboxRepository outboxRepository,
                                   ResendWebhookEventRepository eventRepository,
                                   SuppressionService suppressionService,
                                   String webhookSecret,
                                   boolean allowUnverifiedInDev) {
        this.outboxRepository = outboxRepository;
        this.eventRepository = eventRepository;
        this.suppressionService = suppressionService;
        this.webhookSecret = webhookSecret;
        this.allowUnverifiedInDev = allowUnverifiedInDev;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Backward-compatible testing constructor.
     */
    public ResendWebhookController(EmailOutboxRepository outboxRepository, String webhookSecret) {
        this(outboxRepository, null, null, webhookSecret, false);
    }

    @PostMapping(value = "/resend", consumes = "application/json")
    @Transactional
    public ResponseEntity<?> handleResendWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "svix-id", required = false) String svixId,
            @RequestHeader(value = "svix-timestamp", required = false) String svixTimestamp,
            @RequestHeader(value = "svix-signature", required = false) String svixSignature) {

        // 1. Fail-closed Svix signature verification
        if (webhookSecret != null && !webhookSecret.trim().isEmpty()) {
            if (svixId == null || svixTimestamp == null || svixSignature == null) {
                log.warn("[WEBHOOK] Missing Svix verification headers on inbound Resend webhook");
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Missing webhook signature headers");
            }

            try {
                Map<String, List<String>> headerMap = new HashMap<>();
                headerMap.put("svix-id", List.of(svixId));
                headerMap.put("svix-timestamp", List.of(svixTimestamp));
                headerMap.put("svix-signature", List.of(svixSignature));

                java.net.http.HttpHeaders httpHeaders = java.net.http.HttpHeaders.of(headerMap, (k, v) -> true);
                Webhook webhook = new Webhook(webhookSecret.trim());
                webhook.verify(rawPayload, httpHeaders);
            } catch (WebhookVerificationException | IllegalArgumentException ex) {
                log.warn("[WEBHOOK] Svix signature verification failed for Resend webhook: {}", ex.getMessage());
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid webhook signature");
            } catch (Exception ex) {
                log.error("[WEBHOOK] Unexpected error verifying webhook: {}", ex.getMessage());
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Verification error");
            }
        } else {
            if (!allowUnverifiedInDev) {
                log.error("[WEBHOOK] RESEND_WEBHOOK_SIGNING_SECRET is not configured and allowUnverifiedInDev is false. Webhook rejected.");
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Webhook signing secret is not configured");
            }
            log.warn("[WEBHOOK] RESEND_WEBHOOK_SIGNING_SECRET is not configured. Webhook accepted without signature validation (development mode only).");
        }

        // 2. Durable deduplication via svix-id
        if (svixId != null && !svixId.isBlank() && eventRepository != null) {
            if (eventRepository.existsBySvixId(svixId)) {
                log.info("[WEBHOOK] Duplicate event with svix-id {} already processed. Acknowledging with 200 OK.", svixId);
                return ResponseEntity.ok(Map.of("received", true, "duplicate", true));
            }
        }

        try {
            JsonNode root = objectMapper.readTree(rawPayload);
            String eventType = root.path("type").asText("");
            JsonNode dataNode = root.path("data");
            String emailId = dataNode.path("email_id").asText(null);

            if (emailId == null || emailId.isBlank()) {
                emailId = dataNode.path("id").asText(null);
            }

            // Extract recipient email for suppression handling
            String recipientEmail = null;
            if (dataNode.path("to").isArray() && !dataNode.path("to").isEmpty()) {
                recipientEmail = dataNode.path("to").get(0).asText();
            }

            // 3. Polymorphic parsing of tags (handles Object or Array)
            Map<String, String> tags = parseTags(dataNode.path("tags"));
            String outboxIdStr = tags.get("outbox_id");
            UUID outboxUuid = null;
            if (outboxIdStr != null && !outboxIdStr.isBlank()) {
                try {
                    outboxUuid = UUID.fromString(outboxIdStr);
                } catch (IllegalArgumentException e) {
                    log.warn("[WEBHOOK] Malformed outbox_id tag: {}", outboxIdStr);
                }
            }

            log.info("[WEBHOOK] Inbound Resend event received: type={}, emailId={}, outboxId={}",
                    eventType, emailId, outboxUuid);

            OffsetDateTime now = OffsetDateTime.now();
            int rowsUpdated = 0;
            String executionStatus = "PROCESSED";

            // 4. Dual-Path Correlation & Terminal State Protection
            switch (eventType.toLowerCase(Locale.ROOT)) {
                case "email.delivered" -> {
                    rowsUpdated = updateOutboxStatus(emailId, outboxUuid, "DELIVERED", now);
                    log.info("[WEBHOOK] Event {} marked status DELIVERED (rows updated: {})", emailId, rowsUpdated);
                }
                case "email.bounced" -> {
                    rowsUpdated = updateOutboxStatus(emailId, outboxUuid, "BOUNCED", now);
                    if (suppressionService != null && recipientEmail != null) {
                        suppressionService.recordSuppression(recipientEmail, "BOUNCE", outboxUuid, emailId);
                    }
                    log.warn("[WEBHOOK] Event {} marked status BOUNCED (rows updated: {})", emailId, rowsUpdated);
                }
                case "email.complained" -> {
                    rowsUpdated = updateOutboxStatus(emailId, outboxUuid, "COMPLAINED", now);
                    if (suppressionService != null && recipientEmail != null) {
                        suppressionService.recordSuppression(recipientEmail, "COMPLAINT", outboxUuid, emailId);
                    }
                    log.warn("[WEBHOOK] Event {} marked status COMPLAINED (rows updated: {})", emailId, rowsUpdated);
                }
                case "email.sent" -> {
                    // Backfill provider_message_id if absent without regressing terminal status
                    if (outboxUuid != null && emailId != null) {
                        rowsUpdated = outboxRepository.updateStatusById(outboxUuid, emailId, "ACCEPTED", now);
                        log.info("[WEBHOOK] Event email.sent backfilled provider ID {} for outbox {} (rows: {})",
                                emailId, outboxUuid, rowsUpdated);
                    }
                }
                case "email.delivery_delayed" -> {
                    log.info("[WEBHOOK] Informational event email.delivery_delayed for emailId {}", emailId);
                    rowsUpdated = 1; // treated as acknowledged
                }
                default -> {
                    log.info("[WEBHOOK] Unhandled event type: {}", eventType);
                    executionStatus = "IGNORED";
                }
            }

            if (rowsUpdated == 0 && !"IGNORED".equals(executionStatus)) {
                executionStatus = "UNMATCHED";
                log.warn("[WEBHOOK] Unmatched webhook event: type={}, emailId={}, outboxId={}",
                        eventType, emailId, outboxUuid);
            }

            // 5. Persist event in resend_webhook_events
            if (eventRepository != null) {
                String effectiveSvixId = svixId != null && !svixId.isBlank()
                        ? svixId
                        : "generated_" + UUID.randomUUID();
                ResendWebhookEvent event = new ResendWebhookEvent(
                        effectiveSvixId,
                        eventType,
                        emailId,
                        outboxUuid,
                        rawPayload,
                        executionStatus
                );
                try {
                    eventRepository.save(event);
                } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                    log.info("[WEBHOOK] Concurrent duplicate event {} already inserted by competing thread. Acknowledging with 200 OK.", effectiveSvixId);
                    return ResponseEntity.ok(Map.of("received", true, "duplicate", true));
                }
            }

            return ResponseEntity.ok(Map.of("received", true, "status", executionStatus));
        } catch (Exception ex) {
            log.error("[WEBHOOK] Error processing Resend webhook payload: {}", ex.getMessage(), ex);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Malformed webhook payload");
        }
    }

    /**
     * Executes dual-path correlation: attempts provider_message_id first, falling back to outbox_id.
     */
    private int updateOutboxStatus(String emailId, UUID outboxUuid, String newStatus, OffsetDateTime now) {
        int updated = 0;
        if (emailId != null && !emailId.isBlank()) {
            updated = outboxRepository.updateStatusByProviderMessageId(emailId, newStatus, now);
        }
        if (updated == 0 && outboxUuid != null) {
            updated = outboxRepository.updateStatusById(outboxUuid, emailId, newStatus, now);
        }
        return updated;
    }

    /**
     * Polymorphic parser for Resend webhook tags.
     * Supports both:
     * 1. Map/Object format: {"outbox_id": "...", "email_type": "..."}
     * 2. Array of objects: [{"name": "outbox_id", "value": "..."}, {"name": "email_type", "value": "..."}]
     */
    static Map<String, String> parseTags(JsonNode tagsNode) {
        Map<String, String> tags = new HashMap<>();
        if (tagsNode == null || tagsNode.isNull() || tagsNode.isMissingNode()) {
            return tags;
        }

        if (tagsNode.isObject()) {
            tagsNode.fields().forEachRemaining(entry -> {
                if (entry.getValue().isValueNode()) {
                    tags.put(entry.getKey(), entry.getValue().asText());
                }
            });
        } else if (tagsNode.isArray()) {
            for (JsonNode tagElement : tagsNode) {
                if (tagElement.isObject()) {
                    String name = tagElement.path("name").asText(null);
                    String value = tagElement.path("value").asText(null);
                    if (name != null && value != null) {
                        tags.put(name, value);
                    }
                }
            }
        }
        return tags;
    }
}
