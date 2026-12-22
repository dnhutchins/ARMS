-- =============================================================================
-- V14: Backfill what V13 added, for rows written before it
-- =============================================================================
-- Separate from V13 because V13 has already been applied to existing databases.

-- 1. arms_decisions.campaign_run_id. Decisions are listed per run by this column, so
--    without it a run decided before V13 shows no decisions. Assign each legacy decision
--    to the latest run of its campaign that had started when it was made.
UPDATE arms_decisions d
    SET campaign_run_id = (
        SELECT cr.id
        FROM arms_campaign_runs cr
        WHERE cr.campaign_id = COALESCE(d.campaign_id, si.campaign_id)
          AND COALESCE(cr.started_at, cr.created_at) <= d.decided_at
        ORDER BY COALESCE(cr.started_at, cr.created_at) DESC
        LIMIT 1)
    FROM arms_scope_items si
    WHERE si.id = d.scope_item_id
      AND d.campaign_run_id IS NULL;

-- 2. arms_remediation_dispatches.wire_decision_id. Completion events name the Decision id.
--    Before V13 ARMS sent the decision's idempotency_key as that id, and a dispatch was
--    written in the same request as its decision. Pick the decision on the same item, with
--    the same value, made closest in time to the dispatch.
UPDATE arms_remediation_dispatches rd
    SET wire_decision_id = (
        SELECT d.idempotency_key
        FROM arms_decisions d
        WHERE d.scope_item_id = rd.scope_item_id
          AND d.decision = rd.triggering_decision
        ORDER BY ABS(EXTRACT(EPOCH FROM (d.decided_at - COALESCE(rd.dispatched_at, rd.created_at))))
        LIMIT 1)
    WHERE rd.wire_decision_id IS NULL;
