-- V35: Dedicated Atomic AI Daily Quota Accounting Table
-- Provides conditional atomic reservation without requiring external distributed cache clusters (e.g. Redis).
-- Strictly forward-only schema migration.

CREATE TABLE IF NOT EXISTS ai_daily_quota (
    quota_date DATE PRIMARY KEY,
    reserved_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ai_daily_quota_date ON ai_daily_quota(quota_date);
