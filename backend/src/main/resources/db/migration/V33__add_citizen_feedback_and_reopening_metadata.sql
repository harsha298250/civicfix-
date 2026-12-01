-- V33: Add Citizen Feedback, Satisfaction Rating, Citizen Requested Priority, and Reopening Metadata
-- Prepared for CivicFix Phase 3: Complaint Lifecycle & Case Management
-- NOTE: Local preparation only. Do NOT execute against remote/production database.

ALTER TABLE complaints
    ADD COLUMN IF NOT EXISTS citizen_requested_priority VARCHAR(20),
    ADD COLUMN IF NOT EXISTS satisfaction_rating INTEGER,
    ADD COLUMN IF NOT EXISTS feedback_comments TEXT,
    ADD COLUMN IF NOT EXISTS feedback_submitted_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS last_reopened_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS last_reopened_reason TEXT,
    ADD COLUMN IF NOT EXISTS last_reopened_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL;

-- Satisfaction rating must be within standard 1 to 5 stars
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_complaints_satisfaction_rating'
    ) THEN
        ALTER TABLE complaints
            ADD CONSTRAINT chk_complaints_satisfaction_rating
            CHECK (satisfaction_rating IS NULL OR (satisfaction_rating >= 1 AND satisfaction_rating <= 5));
    END IF;
END $$;

-- Performance indexes for analytics and filtering
CREATE INDEX IF NOT EXISTS idx_complaints_satisfaction_rating
    ON complaints (satisfaction_rating)
    WHERE satisfaction_rating IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_complaints_last_reopened_at
    ON complaints (last_reopened_at)
    WHERE last_reopened_at IS NOT NULL;
