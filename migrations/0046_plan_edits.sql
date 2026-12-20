-- Plan editing (ADR-042): origin of a generated plan, manual exceptions, and start/cancel.
-- origin_on/origin_weekday keep the series slot separate from planned_on, which a move changes.
ALTER TABLE plans ADD COLUMN origin_on TEXT;
ALTER TABLE plans ADD COLUMN origin_weekday INTEGER;
ALTER TABLE plans ADD COLUMN edited_at TEXT;
ALTER TABLE plans ADD COLUMN started_at TEXT;
ALTER TABLE plans ADD COLUMN cancelled_at TEXT;

UPDATE plans SET origin_on = planned_on;

-- A routine or program row that still points at the plan knows the slot it was planned for.
UPDATE plans SET origin_on = (
  SELECT rr.planned_on FROM routine_runs rr WHERE rr.plan_id = plans.id ORDER BY rr.planned_on LIMIT 1
)
WHERE EXISTS (SELECT 1 FROM routine_runs rr WHERE rr.plan_id = plans.id);

UPDATE plans SET origin_on = (
  SELECT pd.planned_on FROM program_run_days pd WHERE pd.plan_id = plans.id ORDER BY pd.planned_on LIMIT 1
)
WHERE program_run_id IS NOT NULL
  AND EXISTS (SELECT 1 FROM program_run_days pd WHERE pd.plan_id = plans.id);

-- strftime %w counts Sunday as 0; ISO counts Monday as 1.
UPDATE plans SET origin_weekday = ((CAST(strftime('%w', origin_on) AS INTEGER) + 6) % 7) + 1;

-- Conservative: a row changed after creation may hold a manual edit. Series never rewrite it.
UPDATE plans SET edited_at = updated_at WHERE updated_at <> created_at;

CREATE INDEX idx_routine_runs_plan ON routine_runs (plan_id);
CREATE INDEX idx_plans_started ON plans (user_id, started_at) WHERE started_at IS NOT NULL;

-- Revision guard for series apply: the apply batch inserts a row with ok = 1 only when every
-- guarded row still matches the preview, and deletes it again in the same batch. A mismatch
-- inserts NULL and fails the NOT NULL check, rolling the whole batch back.
CREATE TABLE plan_apply_guards (
  revision TEXT PRIMARY KEY,
  ok INTEGER NOT NULL CHECK (ok = 1)
);
