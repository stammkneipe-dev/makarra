-- Programs (ADR Trainingspläne). A built-in program has user_id NULL and a slug id; a custom one a UUID.
CREATE TABLE programs (
  id TEXT PRIMARY KEY,
  user_id TEXT REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  title TEXT NOT NULL,
  description TEXT,
  experience TEXT NOT NULL DEFAULT 'beginner' CHECK (experience IN ('beginner', 'intermediate')),
  equipment TEXT NOT NULL DEFAULT 'gym' CHECK (equipment IN ('gym', 'dumbbells')),
  sessions_per_week INTEGER NOT NULL CHECK (sessions_per_week BETWEEN 1 AND 7),
  weeks INTEGER NOT NULL CHECK (weeks BETWEEN 1 AND 26),
  deload_week INTEGER CHECK (deload_week BETWEEN 1 AND 26),
  deload_load_percent INTEGER NOT NULL DEFAULT 70 CHECK (deload_load_percent BETWEEN 30 AND 100),
  next_program_id TEXT REFERENCES programs(id) ON DELETE SET NULL,
  position INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  CHECK (deload_week IS NULL OR deload_week <= weeks),
  UNIQUE (user_id, client_request_id)
);
CREATE INDEX idx_programs_user ON programs (user_id);
CREATE INDEX idx_programs_next ON programs (next_program_id);

CREATE TABLE program_workouts (
  id TEXT PRIMARY KEY,
  program_id TEXT NOT NULL REFERENCES programs(id) ON DELETE CASCADE,
  position INTEGER NOT NULL,
  title TEXT NOT NULL,
  UNIQUE (program_id, position)
);

-- One entry is uniform sets (3 x 5). progression is a JSON rule, parsed with Zod at the boundary.
-- warmup_sets is a JSON array of warm-up targets [{ "reps", "weight_kg", "rest_seconds" }] (ADR-009);
-- plans copy them unchanged and no rule reads them.
-- duration_s, distance_m, level are the cardio target of ADR-005; strength entries leave them NULL.
CREATE TABLE program_exercises (
  id TEXT PRIMARY KEY,
  workout_id TEXT NOT NULL REFERENCES program_workouts(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id),
  position INTEGER NOT NULL,
  sets INTEGER NOT NULL CHECK (sets BETWEEN 1 AND 20),
  reps INTEGER NOT NULL CHECK (reps BETWEEN 1 AND 100),
  rest_seconds INTEGER NOT NULL DEFAULT 120,
  duration_s INTEGER,
  distance_m INTEGER,
  level INTEGER,
  main INTEGER NOT NULL DEFAULT 0 CHECK (main IN (0, 1)),
  progression TEXT NOT NULL DEFAULT '{"kind":"none"}',
  warmup_sets TEXT NOT NULL DEFAULT '[]',
  notes TEXT,
  UNIQUE (workout_id, position)
);
CREATE INDEX idx_program_exercises_exercise ON program_exercises (exercise_id);

-- A started program. workouts is the copy taken at start: [{ "title", "exercise_ids": [] }].
CREATE TABLE program_runs (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  program_id TEXT REFERENCES programs(id) ON DELETE SET NULL,
  title TEXT NOT NULL,
  workouts TEXT NOT NULL,
  sessions_per_week INTEGER NOT NULL,
  weeks INTEGER NOT NULL,
  deload_week INTEGER,
  deload_load_percent INTEGER NOT NULL,
  weekdays TEXT NOT NULL DEFAULT '[]',
  progressive INTEGER NOT NULL DEFAULT 1 CHECK (progressive IN (0, 1)),
  status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'completed', 'ended')),
  sessions_done INTEGER NOT NULL DEFAULT 0,
  started_on TEXT NOT NULL,
  finished_on TEXT,
  dismissed_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, client_request_id)
);
CREATE UNIQUE INDEX idx_program_runs_one_active ON program_runs (user_id) WHERE status = 'active';
CREATE INDEX idx_program_runs_program ON program_runs (program_id);

-- Targets and progression state per exercise of a run, copied at start.
CREATE TABLE program_run_exercises (
  run_id TEXT NOT NULL REFERENCES program_runs(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id),
  sets INTEGER NOT NULL,
  reps INTEGER NOT NULL,
  rest_seconds INTEGER NOT NULL,
  duration_s INTEGER,
  distance_m INTEGER,
  level INTEGER,
  main INTEGER NOT NULL DEFAULT 0 CHECK (main IN (0, 1)),
  progression TEXT NOT NULL,
  warmup_sets TEXT NOT NULL DEFAULT '[]',
  start_weight_kg REAL,
  weight_kg REAL,
  last_lifted_kg REAL,
  fail_streak INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (run_id, exercise_id)
);
CREATE INDEX idx_program_run_exercises_exercise ON program_run_exercises (exercise_id);

-- One row per counted session. The unique plan_id makes a retried PATCH count once.
CREATE TABLE program_run_sessions (
  run_id TEXT NOT NULL REFERENCES program_runs(id) ON DELETE CASCADE,
  number INTEGER NOT NULL,
  plan_id TEXT UNIQUE REFERENCES plans(id) ON DELETE SET NULL,
  session_id TEXT REFERENCES sessions_data(id) ON DELETE SET NULL,
  performed_on TEXT NOT NULL,
  volume_kg REAL NOT NULL DEFAULT 0,
  PRIMARY KEY (run_id, number)
);
CREATE INDEX idx_program_run_sessions_session ON program_run_sessions (session_id);

-- Weekday slots the generator has handled; outlives a deleted plan, like routine_runs.
CREATE TABLE program_run_days (
  run_id TEXT NOT NULL REFERENCES program_runs(id) ON DELETE CASCADE,
  planned_on TEXT NOT NULL,
  plan_id TEXT REFERENCES plans(id) ON DELETE SET NULL,
  PRIMARY KEY (run_id, planned_on)
);
CREATE INDEX idx_program_run_days_plan ON program_run_days (plan_id);

ALTER TABLE plans ADD COLUMN program_run_id TEXT REFERENCES program_runs(id) ON DELETE SET NULL;
ALTER TABLE plans ADD COLUMN program_session INTEGER;
CREATE INDEX idx_plans_program_run ON plans (program_run_id);

-- The built-in programs (ADR Trainingspläne). Hand-maintained like 0008; ids are stable slugs.
-- Re-running updates built-in rows only; next_program_id follows in an UPDATE because programs point at each other.
INSERT INTO programs (id, user_id, client_request_id, title, description, experience, equipment,
  sessions_per_week, weeks, deload_week, deload_load_percent, next_program_id, position, created_at,
  updated_at) VALUES
  ('ganzkoerper-einsteiger-3', NULL, NULL, 'Ganzkörper Einsteiger',
    'Zwei Ganzkörper-Trainings im Wechsel, dreimal pro Woche. Wenige Grundübungen, jede Einheit etwas mehr Gewicht.',
    'beginner', 'gym', 3, 8, NULL, 70, NULL, 1, '2026-12-03T00:00:00.000Z', '2026-12-03T00:00:00.000Z'),
  ('kurzhantel-ganzkoerper-3', NULL, NULL, 'Kurzhantel Ganzkörper',
    'Zwei Ganzkörper-Trainings nur mit Kurzhanteln, dreimal pro Woche, ohne Bank. Gewichte gelten pro Hantel.',
    'beginner', 'dumbbells', 3, 8, NULL, 70, NULL, 2, '2026-12-03T00:00:00.000Z', '2026-12-03T00:00:00.000Z'),
  ('oberkoerper-unterkoerper-4', NULL, NULL, 'Oberkörper/Unterkörper',
    'Oberkörper und Unterkörper im Wechsel, viermal pro Woche. In Woche 5 trainierst du leichter.',
    'intermediate', 'gym', 4, 8, 5, 70, NULL, 3, '2026-12-03T00:00:00.000Z', '2026-12-03T00:00:00.000Z'),
  ('push-pull-beine-3', NULL, NULL, 'Push/Pull/Beine',
    'Drücken, Ziehen und Beine an je einem Tag, dreimal pro Woche. Jede Muskelgruppe einmal pro Woche mit viel Volumen.',
    'intermediate', 'gym', 3, 8, NULL, 70, NULL, 4, '2026-12-03T00:00:00.000Z', '2026-12-03T00:00:00.000Z'),
  ('push-pull-beine-6', NULL, NULL, 'Push/Pull/Beine',
    'Drücken, Ziehen und Beine zweimal pro Woche, sechs Einheiten. In Woche 5 trainierst du leichter.',
    'intermediate', 'gym', 6, 8, 5, 70, NULL, 5, '2026-12-03T00:00:00.000Z', '2026-12-03T00:00:00.000Z')
ON CONFLICT (id) DO UPDATE SET
  title = excluded.title,
  description = excluded.description,
  experience = excluded.experience,
  equipment = excluded.equipment,
  sessions_per_week = excluded.sessions_per_week,
  weeks = excluded.weeks,
  deload_week = excluded.deload_week,
  deload_load_percent = excluded.deload_load_percent,
  position = excluded.position,
  updated_at = excluded.updated_at
WHERE programs.user_id IS NULL;

INSERT INTO program_workouts (id, program_id, position, title) VALUES
  ('ganzkoerper-einsteiger-3:a', 'ganzkoerper-einsteiger-3', 1, 'Ganzkörper A'),
  ('ganzkoerper-einsteiger-3:b', 'ganzkoerper-einsteiger-3', 2, 'Ganzkörper B'),
  ('kurzhantel-ganzkoerper-3:a', 'kurzhantel-ganzkoerper-3', 1, 'Kurzhantel A'),
  ('kurzhantel-ganzkoerper-3:b', 'kurzhantel-ganzkoerper-3', 2, 'Kurzhantel B'),
  ('oberkoerper-unterkoerper-4:a', 'oberkoerper-unterkoerper-4', 1, 'Oberkörper A'),
  ('oberkoerper-unterkoerper-4:b', 'oberkoerper-unterkoerper-4', 2, 'Unterkörper A'),
  ('oberkoerper-unterkoerper-4:c', 'oberkoerper-unterkoerper-4', 3, 'Oberkörper B'),
  ('oberkoerper-unterkoerper-4:d', 'oberkoerper-unterkoerper-4', 4, 'Unterkörper B'),
  ('push-pull-beine-3:a', 'push-pull-beine-3', 1, 'Push'),
  ('push-pull-beine-3:b', 'push-pull-beine-3', 2, 'Pull'),
  ('push-pull-beine-3:c', 'push-pull-beine-3', 3, 'Beine'),
  ('push-pull-beine-6:a', 'push-pull-beine-6', 1, 'Push'),
  ('push-pull-beine-6:b', 'push-pull-beine-6', 2, 'Pull'),
  ('push-pull-beine-6:c', 'push-pull-beine-6', 3, 'Beine')
ON CONFLICT (id) DO UPDATE SET position = excluded.position, title = excluded.title;

INSERT INTO program_exercises (id, workout_id, exercise_id, position, sets, reps, rest_seconds, main,
  progression) VALUES
  ('ganzkoerper-einsteiger-3:a:1', 'ganzkoerper-einsteiger-3:a', 'barbell-squat', 1, 3, 5, 180, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('ganzkoerper-einsteiger-3:a:2', 'ganzkoerper-einsteiger-3:a', 'barbell-bench-press-medium-grip', 2, 3, 5, 180, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('ganzkoerper-einsteiger-3:a:3', 'ganzkoerper-einsteiger-3:a', 'wide-grip-lat-pulldown', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('ganzkoerper-einsteiger-3:a:4', 'ganzkoerper-einsteiger-3:a', 'plank', 4, 3, 1, 60, 0, '{"kind":"none"}'),
  ('ganzkoerper-einsteiger-3:b:1', 'ganzkoerper-einsteiger-3:b', 'barbell-squat', 1, 3, 5, 180, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('ganzkoerper-einsteiger-3:b:2', 'ganzkoerper-einsteiger-3:b', 'standing-military-press', 2, 3, 5, 180, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('ganzkoerper-einsteiger-3:b:3', 'ganzkoerper-einsteiger-3:b', 'romanian-deadlift', 3, 3, 8, 120, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('ganzkoerper-einsteiger-3:b:4', 'ganzkoerper-einsteiger-3:b', 'seated-cable-rows', 4, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:a:1', 'kurzhantel-ganzkoerper-3:a', 'goblet-squat', 1, 3, 8, 120, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:a:2', 'kurzhantel-ganzkoerper-3:a', 'dumbbell-floor-press', 2, 3, 8, 120, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:a:3', 'kurzhantel-ganzkoerper-3:a', 'one-arm-dumbbell-row', 3, 3, 8, 120, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:a:4', 'kurzhantel-ganzkoerper-3:a', 'dumbbell-shoulder-press', 4, 2, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:a:5', 'kurzhantel-ganzkoerper-3:a', 'plank', 5, 3, 1, 60, 0, '{"kind":"none"}'),
  ('kurzhantel-ganzkoerper-3:b:1', 'kurzhantel-ganzkoerper-3:b', 'dumbbell-lunges', 1, 3, 8, 120, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:b:2', 'kurzhantel-ganzkoerper-3:b', 'stiff-legged-dumbbell-deadlift', 2, 3, 8, 120, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:b:3', 'kurzhantel-ganzkoerper-3:b', 'pushups', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:b:4', 'kurzhantel-ganzkoerper-3:b', 'bent-over-two-dumbbell-row', 4, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('kurzhantel-ganzkoerper-3:b:5', 'kurzhantel-ganzkoerper-3:b', 'hammer-curls', 5, 2, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:a:1', 'oberkoerper-unterkoerper-4:a', 'barbell-bench-press-medium-grip', 1, 4, 6, 180, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:a:2', 'oberkoerper-unterkoerper-4:a', 'bent-over-barbell-row', 2, 4, 6, 150, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:a:3', 'oberkoerper-unterkoerper-4:a', 'seated-dumbbell-press', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:a:4', 'oberkoerper-unterkoerper-4:a', 'wide-grip-lat-pulldown', 4, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:a:5', 'oberkoerper-unterkoerper-4:a', 'dumbbell-bicep-curl', 5, 2, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:a:6', 'oberkoerper-unterkoerper-4:a', 'triceps-pushdown', 6, 2, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:b:1', 'oberkoerper-unterkoerper-4:b', 'barbell-squat', 1, 4, 6, 180, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:b:2', 'oberkoerper-unterkoerper-4:b', 'romanian-deadlift', 2, 3, 8, 120, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:b:3', 'oberkoerper-unterkoerper-4:b', 'leg-press', 3, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:b:4', 'oberkoerper-unterkoerper-4:b', 'lying-leg-curls', 4, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:b:5', 'oberkoerper-unterkoerper-4:b', 'standing-calf-raises', 5, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:c:1', 'oberkoerper-unterkoerper-4:c', 'standing-military-press', 1, 4, 6, 180, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:c:2', 'oberkoerper-unterkoerper-4:c', 'incline-dumbbell-press', 2, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:c:3', 'oberkoerper-unterkoerper-4:c', 'seated-cable-rows', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:c:4', 'oberkoerper-unterkoerper-4:c', 'close-grip-front-lat-pulldown', 4, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:c:5', 'oberkoerper-unterkoerper-4:c', 'side-lateral-raise', 5, 3, 12, 120, 0, '{"kind":"double","rep_min":12,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:c:6', 'oberkoerper-unterkoerper-4:c', 'face-pull', 6, 2, 12, 120, 0, '{"kind":"double","rep_min":12,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:d:1', 'oberkoerper-unterkoerper-4:d', 'barbell-deadlift', 1, 3, 5, 180, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:d:2', 'oberkoerper-unterkoerper-4:d', 'dumbbell-lunges', 2, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:d:3', 'oberkoerper-unterkoerper-4:d', 'leg-extensions', 3, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:d:4', 'oberkoerper-unterkoerper-4:d', 'seated-calf-raise', 4, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('oberkoerper-unterkoerper-4:d:5', 'oberkoerper-unterkoerper-4:d', 'hanging-leg-raise', 5, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:a:1', 'push-pull-beine-3:a', 'barbell-bench-press-medium-grip', 1, 4, 6, 180, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:a:2', 'push-pull-beine-3:a', 'seated-dumbbell-press', 2, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:a:3', 'push-pull-beine-3:a', 'incline-dumbbell-press', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:a:4', 'push-pull-beine-3:a', 'side-lateral-raise', 4, 3, 12, 120, 0, '{"kind":"double","rep_min":12,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:a:5', 'push-pull-beine-3:a', 'triceps-pushdown', 5, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:b:1', 'push-pull-beine-3:b', 'bent-over-barbell-row', 1, 4, 6, 150, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:b:2', 'push-pull-beine-3:b', 'wide-grip-lat-pulldown', 2, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:b:3', 'push-pull-beine-3:b', 'seated-cable-rows', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:b:4', 'push-pull-beine-3:b', 'face-pull', 4, 3, 12, 120, 0, '{"kind":"double","rep_min":12,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:b:5', 'push-pull-beine-3:b', 'dumbbell-bicep-curl', 5, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:b:6', 'push-pull-beine-3:b', 'hammer-curls', 6, 2, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:c:1', 'push-pull-beine-3:c', 'barbell-squat', 1, 4, 6, 180, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:c:2', 'push-pull-beine-3:c', 'romanian-deadlift', 2, 3, 8, 120, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:c:3', 'push-pull-beine-3:c', 'leg-press', 3, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:c:4', 'push-pull-beine-3:c', 'lying-leg-curls', 4, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-3:c:5', 'push-pull-beine-3:c', 'standing-calf-raises', 5, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:a:1', 'push-pull-beine-6:a', 'barbell-bench-press-medium-grip', 1, 4, 6, 180, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:a:2', 'push-pull-beine-6:a', 'seated-dumbbell-press', 2, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:a:3', 'push-pull-beine-6:a', 'incline-dumbbell-press', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:a:4', 'push-pull-beine-6:a', 'side-lateral-raise', 4, 3, 12, 120, 0, '{"kind":"double","rep_min":12,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:a:5', 'push-pull-beine-6:a', 'triceps-pushdown', 5, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:b:1', 'push-pull-beine-6:b', 'bent-over-barbell-row', 1, 4, 6, 150, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:b:2', 'push-pull-beine-6:b', 'wide-grip-lat-pulldown', 2, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:b:3', 'push-pull-beine-6:b', 'seated-cable-rows', 3, 3, 8, 120, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:b:4', 'push-pull-beine-6:b', 'face-pull', 4, 3, 12, 120, 0, '{"kind":"double","rep_min":12,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:b:5', 'push-pull-beine-6:b', 'dumbbell-bicep-curl', 5, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:b:6', 'push-pull-beine-6:b', 'hammer-curls', 6, 2, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:c:1', 'push-pull-beine-6:c', 'barbell-squat', 1, 4, 6, 180, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:c:2', 'push-pull-beine-6:c', 'romanian-deadlift', 2, 3, 8, 120, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:c:3', 'push-pull-beine-6:c', 'leg-press', 3, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:c:4', 'push-pull-beine-6:c', 'lying-leg-curls', 4, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2.5,"deload_after":3,"deload_percent":10}'),
  ('push-pull-beine-6:c:5', 'push-pull-beine-6:c', 'standing-calf-raises', 5, 3, 10, 120, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":5,"deload_after":3,"deload_percent":10}')
ON CONFLICT (id) DO UPDATE SET
  exercise_id = excluded.exercise_id,
  position = excluded.position,
  sets = excluded.sets,
  reps = excluded.reps,
  rest_seconds = excluded.rest_seconds,
  main = excluded.main,
  progression = excluded.progression;

UPDATE programs SET next_program_id = 'oberkoerper-unterkoerper-4' WHERE id = 'ganzkoerper-einsteiger-3' AND user_id IS NULL;
UPDATE programs SET next_program_id = 'ganzkoerper-einsteiger-3' WHERE id = 'kurzhantel-ganzkoerper-3' AND user_id IS NULL;
UPDATE programs SET next_program_id = 'push-pull-beine-6' WHERE id = 'oberkoerper-unterkoerper-4' AND user_id IS NULL;
UPDATE programs SET next_program_id = 'oberkoerper-unterkoerper-4' WHERE id = 'push-pull-beine-3' AND user_id IS NULL;
UPDATE programs SET next_program_id = 'oberkoerper-unterkoerper-4' WHERE id = 'push-pull-beine-6' AND user_id IS NULL;
