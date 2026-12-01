-- ============================================================================
-- V32__create_webhook_events_and_suppression_tables.sql
-- CivicFix Security Workstream S1: Webhook Deduplication, Suppression & Outbox Submission Timestamps
--
-- PREPARED MIGRATION - DO NOT EXECUTE MANUALLY AGAINST ANY ENVIRONMENT
-- ============================================================================

-- 1. Resend Webhook Deduplication and Audit Log Table
CREATE TABLE IF NOT EXISTS resend_webhook_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    svix_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    provider_message_id VARCHAR(128),
    outbox_id UUID,
    payload_json TEXT,
    status VARCHAR(32) NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_resend_webhook_events_svix_id UNIQUE (svix_id)
);

CREATE INDEX IF NOT EXISTS idx_resend_webhook_events_provider_message_id
    ON resend_webhook_events (provider_message_id);

CREATE INDEX IF NOT EXISTS idx_resend_webhook_events_outbox_id
    ON resend_webhook_events (outbox_id);

CREATE INDEX IF NOT EXISTS idx_resend_webhook_events_received_at
    ON resend_webhook_events (received_at);

-- 2. Recipient Suppression Table
CREATE TABLE IF NOT EXISTS suppressed_recipients (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email_normalized VARCHAR(255) NOT NULL,
    reason VARCHAR(64) NOT NULL,
    source_outbox_id UUID,
    provider_message_id VARCHAR(128),
    suppressed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_suppressed_recipients_email UNIQUE (email_normalized)
);

CREATE INDEX IF NOT EXISTS idx_suppressed_recipients_email
    ON suppressed_recipients (email_normalized);

-- 3. Add submitted_at column to email_outbox table for idempotency window separation
ALTER TABLE email_outbox
    ADD COLUMN IF NOT EXISTS submitted_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_email_outbox_submitted_at
    ON email_outbox (submitted_at)
    WHERE submitted_at IS NOT NULL;
