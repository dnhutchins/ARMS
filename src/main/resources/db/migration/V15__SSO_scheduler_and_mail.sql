-- =============================================================================
-- V15: Single sign-on, the run scheduler, and campaign email
-- =============================================================================

-- 1. Which identity provider a user signs in through. NULL is a local-password account.
--    A user bound to one provider cannot be signed in by another.
ALTER TABLE arms_users
    ADD COLUMN IF NOT EXISTS auth_source_id UUID REFERENCES arms_connectors(id);

-- 2. Run automation.
--    auto_schedule: the scheduler opens the run on start_date and closes it after end_date.
--    default_decision_value: recorded at close for items nobody decided. It is one of the
--      Source System's own option values (§3.3.1); NULL leaves such items undecided.
--    launch_notified_at / last_reminder_at / reminders_sent: what mail has gone out.
ALTER TABLE arms_campaign_runs
    ADD COLUMN IF NOT EXISTS auto_schedule BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS default_decision_value VARCHAR(255),
    ADD COLUMN IF NOT EXISTS launch_notified_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_reminder_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS reminders_sent INTEGER NOT NULL DEFAULT 0;

--    Runs that exist already were set up before any of this ran by itself. Leave them
--    under manual control and send them no mail: they are not auto-scheduled (the column
--    default), and they count as already notified and fully reminded.
UPDATE arms_campaign_runs
    SET launch_notified_at = COALESCE(started_at, now()),
        reminders_sent = COALESCE(max_reminders, 0)
    WHERE state <> 'pending';

--    New runs are scheduled unless the creator says otherwise.
ALTER TABLE arms_campaign_runs ALTER COLUMN auto_schedule SET DEFAULT true;

-- 3. ShedLock: one replica at a time runs each scheduled job.
CREATE TABLE IF NOT EXISTS shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
