-- Trainer-assigned endurance plans: the athlete keeps the draft, its author is the trainer.
-- A NULL author is the athlete's own draft from T2; started_at guards trainer edits (triathlon plan 7.5).
ALTER TABLE endurance_plans ADD COLUMN author_user_id TEXT REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE endurance_plans ADD COLUMN started_at TEXT;
CREATE INDEX endurance_plans_author_day ON endurance_plans(author_user_id, user_id, planned_on);
