-- ====================================================================================
-- CivicFix Database Migration: V36__add_sla_partial_and_audit_composite_indexes.sql
-- Phase 8 & Consolidated Phase 1-8 fast-track performance optimization.
-- 
-- STATUS: AUTHORED ONLY (STRICTLY UNEXECUTED PER GOVERNANCE)
-- 
-- 1. Partial Index for SLA Overdue Background Escalation Scanner:
--    Supports ComplaintRepository.findOverdueComplaintIdsForEscalation
--    Focuses exclusively on active un-escalated complaints, bypassing resolved/closed rows.
-- 
-- 2. Composite Index for Filtered Audit Log Searches:
--    Supports AuditLogRepository.findLogsWithFilters
--    Eliminates in-memory sort when querying audit_logs by action ordered by created_at DESC.
-- ====================================================================================

-- 1. Partial Index for SLA Overdue Background Job
-- Note: In production zero-downtime deployment, execute outside transactional block with CONCURRENTLY:
-- CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_complaints_sla_overdue_scan ...
CREATE INDEX IF NOT EXISTS idx_complaints_sla_overdue_scan
ON complaints (sla_due_at ASC)
WHERE escalated_at IS NULL 
  AND status NOT IN ('RESOLVED', 'REJECTED', 'PENDING_CITIZEN_CONFIRMATION', 'CLOSED');

COMMENT ON INDEX idx_complaints_sla_overdue_scan IS 
'Partial index accelerating SLA escalation background scanner by indexing only overdue candidate complaints';

-- 2. Composite Index for Filtered Audit Log Search & Ordering
CREATE INDEX IF NOT EXISTS idx_audit_logs_action_created_at
ON audit_logs (action, created_at DESC);

COMMENT ON INDEX idx_audit_logs_action_created_at IS 
'Composite index optimizing administrative audit log filtering by action with created_at DESC ordering';

-- ====================================================================================
-- ROLLBACK SPECIFICATION (Documented for Emergency Rollback Only):
-- DROP INDEX IF EXISTS idx_complaints_sla_overdue_scan;
-- DROP INDEX IF EXISTS idx_audit_logs_action_created_at;
-- ====================================================================================
