CREATE TABLE templates (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  title TEXT NOT NULL,
  notes TEXT,
  weekdays TEXT NOT NULL DEFAULT '[]',
  weights TEXT NOT NULL DEFAULT 'progressive' CHECK (weights IN ('progressive', 'fixed')),
  paused INTEGER NOT NULL DEFAULT 0 CHECK (paused IN (0, 1)),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, client_request_id)
);
CREATE INDEX idx_templates_user ON templates (user_id);

CREATE TABLE template_exercises (
  id TEXT PRIMARY KEY,
  template_id TEXT NOT NULL REFERENCES templates(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id),
  position INTEGER NOT NULL,
  notes TEXT,
  UNIQUE (template_id, position)
);
CREATE INDEX idx_template_exercises_exercise ON template_exercises (exercise_id);

-- duration_s, distance_m, and level are the cardio targets of ADR-005; strength sets leave them NULL.
CREATE TABLE template_sets (
  id TEXT PRIMARY KEY,
  template_exercise_id TEXT NOT NULL REFERENCES template_exercises(id) ON DELETE CASCADE,
  set_number INTEGER NOT NULL,
  reps INTEGER NOT NULL,
  weight_kg REAL,
  rest_seconds INTEGER NOT NULL DEFAULT 120,
  duration_s INTEGER,
  distance_m REAL,
  level INTEGER,
  UNIQUE (template_exercise_id, set_number)
);

-- One row per routine day the generator has handled. It outlives a deleted plan, so the plan stays gone.
CREATE TABLE routine_runs (
  template_id TEXT NOT NULL REFERENCES templates(id) ON DELETE CASCADE,
  planned_on TEXT NOT NULL,
  plan_id TEXT REFERENCES plans(id) ON DELETE SET NULL,
  PRIMARY KEY (template_id, planned_on)
);
