-- Machine settings per user and exercise (#94), e.g. "Sitz: 4". Catalog and own exercises alike;
-- one list per user and exercise, at most 5 entries, replaced as a whole. No per-gym variants yet.
-- Deleting an own exercise drops its settings. A rebuild of exercises like 0007 would drop them all:
-- copy this table aside first.
CREATE TABLE exercise_settings (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id) ON DELETE CASCADE,
  label TEXT NOT NULL CHECK (length(label) BETWEEN 1 AND 24),
  value TEXT NOT NULL CHECK (length(value) BETWEEN 1 AND 24),
  position INTEGER NOT NULL CHECK (position BETWEEN 0 AND 4),
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, exercise_id, label),
  UNIQUE (user_id, exercise_id, position)
);
