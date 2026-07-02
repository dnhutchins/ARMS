-- =============================================================================
-- V9: Fix scope item re-sync SQL errors
-- =============================================================================
-- Problem 1: idx_scope_items_source was a FULL unique index on source_id.
--   When a scope item is soft-deleted and later re-appears in the source system,
--   confirmScopeItems() cannot find it (it filters on deleted_at IS NULL) and
--   inserts a NEW row with the same source_id -> unique constraint violation.
--   Fix: make the unique index PARTIAL so it only applies to live (non-deleted) rows.
--
-- Problem 2: context_data JSONB defaulted to '[]' (a JSON array), but the entity
--   maps context_data to a Map<String,Object> ('{}'). Rows created via the DB
--   default deserialize into a Map and fail. Fix the default to an empty object.
-- =============================================================================

-- Recreate the source_id unique index as partial (live rows only)
DROP INDEX IF EXISTS idx_scope_items_source;
CREATE UNIQUE INDEX idx_scope_items_source
    ON arms_scope_items(source_id)
    WHERE deleted_at IS NULL AND source_id IS NOT NULL;

-- Fix the context_data default to an empty JSON object and normalize existing arrays
ALTER TABLE arms_scope_items ALTER COLUMN context_data SET DEFAULT '{}'::jsonb;
UPDATE arms_scope_items
    SET context_data = '{}'::jsonb
    WHERE context_data IS NULL OR jsonb_typeof(context_data) <> 'object';
