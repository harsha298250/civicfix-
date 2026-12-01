package com.civicfix.mail;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * ResendWebhookEvent
 *
 * Durable audit log and deduplication record for inbound Resend webhook events
 * verified via Svix signature headers.
 */
@Entity
@Table(name = "resend_webhook_events")
public class ResendWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private UUID id;

    @Column(name = "svix_id", nullable = false, unique = true, length = 128)
    private String svixId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "provider_message_id", length = 128)
    private String providerMessageId;

    @Column(name = "outbox_id")
    private UUID outboxId;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    private String payloadJson;

    @Column(name = "status", nullable = false, length = 32)
    private String status; // PROCESSED, UNMATCHED, DUPLICATE, IGNORED

    @Column(name = "received_at", nullable = false)
    private OffsetDateTime receivedAt = OffsetDateTime.now();

    public ResendWebhookEvent() {}

    public ResendWebhookEvent(String svixId, String eventType, String providerMessageId, UUID outboxId, String payloadJson, String status) {
        this.svixId = svixId;
        this.eventType = eventType;
        this.providerMessageId = providerMessageId;
        this.outboxId = outboxId;
        this.payloadJson = payloadJson;
        this.status = status;
        this.receivedAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getSvixId() {
        return svixId;
    }

    public void setSvixId(String svixId) {
        this.svixId = svixId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public void setProviderMessageId(String providerMessageId) {
        this.providerMessageId = providerMessageId;
    }

    public UUID getOutboxId() {
        return outboxId;
    }

    public void setOutboxId(UUID outboxId) {
        this.outboxId = outboxId;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public void setPayloadJson(String payloadJson) {
        this.payloadJson = payloadJson;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public OffsetDateTime getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(OffsetDateTime receivedAt) {
        this.receivedAt = receivedAt;
    }
}
