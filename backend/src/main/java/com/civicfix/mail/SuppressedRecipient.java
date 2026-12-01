package com.civicfix.mail;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * SuppressedRecipient
 *
 * Persisted record of email addresses that have bounced, issued a spam complaint,
 * or been administratively suppressed to protect sender reputation and deliverability.
 */
@Entity
@Table(name = "suppressed_recipients")
public class SuppressedRecipient {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private UUID id;

    @Column(name = "email_normalized", nullable = false, unique = true, length = 255)
    private String emailNormalized;

    @Column(name = "reason", nullable = false, length = 64)
    private String reason; // BOUNCE, COMPLAINT, MANUAL

    @Column(name = "source_outbox_id")
    private UUID sourceOutboxId;

    @Column(name = "provider_message_id", length = 128)
    private String providerMessageId;

    @Column(name = "suppressed_at", nullable = false)
    private OffsetDateTime suppressedAt = OffsetDateTime.now();

    public SuppressedRecipient() {}

    public SuppressedRecipient(String emailNormalized, String reason, UUID sourceOutboxId, String providerMessageId) {
        this.emailNormalized = emailNormalized;
        this.reason = reason;
        this.sourceOutboxId = sourceOutboxId;
        this.providerMessageId = providerMessageId;
        this.suppressedAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getEmailNormalized() {
        return emailNormalized;
    }

    public void setEmailNormalized(String emailNormalized) {
        this.emailNormalized = emailNormalized;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public UUID getSourceOutboxId() {
        return sourceOutboxId;
    }

    public void setSourceOutboxId(UUID sourceOutboxId) {
        this.sourceOutboxId = sourceOutboxId;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public void setProviderMessageId(String providerMessageId) {
        this.providerMessageId = providerMessageId;
    }

    public OffsetDateTime getSuppressedAt() {
        return suppressedAt;
    }

    public void setSuppressedAt(OffsetDateTime suppressedAt) {
        this.suppressedAt = suppressedAt;
    }
}
