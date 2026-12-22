-- Track whether a scope item was present in the most recent Source System sync.
-- When the SS stops listing an item that already carries local decision history,
-- ARMS no longer soft-deletes it (that would discard attestation evidence).
-- Instead this flag is set false so reports can distinguish "still reported by the
-- source" from "no longer reported but retained for its decision record".
ALTER TABLE arms_scope_items
    ADD COLUMN reported_last_sync BOOLEAN NOT NULL DEFAULT TRUE;

-- Existing live rows were, by definition, last seen from the source, so TRUE is a
-- safe backfill. A subsequent sync will flip any that the SS no longer lists.
