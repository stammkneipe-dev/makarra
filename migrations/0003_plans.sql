CREATE TABLE plans (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  planned_on TEXT NOT NULL,
  title TEXT NOT NULL,
  notes TEXT,
  status TEXT NOT NULL DEFAULT 'planned' CHECK (status IN ('planned', 'done', 'skipped')),
  session_id TEXT REFERENCES sessions_data(id) ON DELETE SET NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, client_request_id)
);
CREATE INDEX idx_plans_user_date ON plans (user_id, planned_on);

CREATE TABLE plan_exercises (
  id TEXT PRIMARY KEY,
  plan_id TEXT NOT NULL REFERENCES plans(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id),
  position INTEGER NOT NULL,
  notes TEXT,
  UNIQUE (plan_id, position)
);
CREATE INDEX idx_plan_exercises_exercise ON plan_exercises (exercise_id);

CREATE TABLE plan_sets (
  id TEXT PRIMARY KEY,
  plan_exercise_id TEXT NOT NULL REFERENCES plan_exercises(id) ON DELETE CASCADE,
  set_number INTEGER NOT NULL,
  reps INTEGER NOT NULL,
  weight_kg REAL,
  rest_seconds INTEGER NOT NULL DEFAULT 120,
  UNIQUE (plan_exercise_id, set_number)
);
