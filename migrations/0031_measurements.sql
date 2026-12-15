-- Body measurements next to bodyweight (#287): one row per user, day, and kind.
-- Waist, chest, arms and the rest are cm values; the kind list lives in src/measurement-types.ts.
CREATE TABLE measurements (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_on TEXT NOT NULL,
  kind TEXT NOT NULL,
  value_cm REAL NOT NULL,
  notes TEXT,
  created_at TEXT NOT NULL,
  UNIQUE (user_id, measured_on, kind)
);
CREATE INDEX idx_measurements_user_kind_date ON measurements (user_id, kind, measured_on);
