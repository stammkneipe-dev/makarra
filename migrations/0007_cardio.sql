-- Cardio exercises (ADR-005). SQLite cannot change a CHECK in place, so exercises is rebuilt with
-- 'cardio' as a third kind. D1 runs a migration as one transaction and does not let it turn
-- PRAGMA foreign_keys off; defer_foreign_keys postpones the check of session_exercises and
-- plan_exercises, which reference exercises(id) by name, until the commit. The table is copied,
-- dropped, and recreated under its own name: renaming a new table onto it fails in D1.
-- Every column and row is copied unchanged. test/api-cardio.spec.ts runs foreign_key_check.
PRAGMA defer_foreign_keys = on;

CREATE TABLE exercises_backup AS SELECT * FROM exercises;

DROP TABLE exercises;

CREATE TABLE exercises (
  id TEXT PRIMARY KEY,
  user_id TEXT REFERENCES users(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  muscle_group TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('strength', 'bike', 'cardio')),
  video_url TEXT,
  created_at TEXT NOT NULL,
  name_de TEXT,
  instructions TEXT NOT NULL DEFAULT '[]',
  instructions_de TEXT NOT NULL DEFAULT '[]',
  image_count INTEGER NOT NULL DEFAULT 0 CHECK (image_count >= 0)
);

INSERT INTO exercises (id, user_id, name, muscle_group, kind, video_url, created_at, name_de,
  instructions, instructions_de, image_count)
SELECT id, user_id, name, muscle_group, kind, video_url, created_at, name_de, instructions,
  instructions_de, image_count FROM exercises_backup;

DROP TABLE exercises_backup;

CREATE INDEX idx_exercises_user ON exercises (user_id);

-- A cardio set is one interval: duration_s is required there, reps is 1 and weight_kg 0. A
-- strength set leaves all three NULL. The kind rule lives at the API boundary.
ALTER TABLE sets ADD COLUMN duration_s INTEGER CHECK (duration_s BETWEEN 1 AND 36000);
ALTER TABLE sets ADD COLUMN distance_m INTEGER CHECK (distance_m BETWEEN 0 AND 100000);
ALTER TABLE sets ADD COLUMN level INTEGER CHECK (level BETWEEN 0 AND 50);

ALTER TABLE plan_sets ADD COLUMN duration_s INTEGER CHECK (duration_s BETWEEN 1 AND 36000);
ALTER TABLE plan_sets ADD COLUMN distance_m INTEGER CHECK (distance_m BETWEEN 0 AND 100000);
ALTER TABLE plan_sets ADD COLUMN level INTEGER CHECK (level BETWEEN 0 AND 50);
