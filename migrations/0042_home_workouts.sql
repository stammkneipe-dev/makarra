-- Home workouts and ready workouts (ADR-037). SQLite cannot change a CHECK in place, so programs is
-- rebuilt with 'home' as a third equipment value, like sessions_data in 0020. programs is
-- referenced with ON DELETE actions (program_workouts, translations and grants cascade,
-- program_runs and next_program_id are set null): DROP TABLE runs an implicit DELETE. So every
-- id is first moved aside; no reference has an ON UPDATE action, the children keep the old id,
-- and the drop deletes rows nobody points at. defer_foreign_keys holds the dangling references
-- until the commit, when the copy has put every id back. test/home-workouts.spec.ts runs
-- foreign_key_check.
PRAGMA defer_foreign_keys = on;

CREATE TABLE programs_backup AS SELECT * FROM programs;

UPDATE programs SET id = 'migrating-0042:' || id;

DROP TABLE programs;

CREATE TABLE programs (
  id TEXT PRIMARY KEY,
  user_id TEXT REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  title TEXT NOT NULL,
  description TEXT,
  experience TEXT NOT NULL DEFAULT 'beginner' CHECK (experience IN ('beginner', 'intermediate')),
  equipment TEXT NOT NULL DEFAULT 'gym' CHECK (equipment IN ('gym', 'dumbbells', 'home')),
  sessions_per_week INTEGER NOT NULL CHECK (sessions_per_week BETWEEN 1 AND 7),
  weeks INTEGER NOT NULL CHECK (weeks BETWEEN 1 AND 26),
  deload_week INTEGER CHECK (deload_week BETWEEN 1 AND 26),
  deload_load_percent INTEGER NOT NULL DEFAULT 70 CHECK (deload_load_percent BETWEEN 30 AND 100),
  next_program_id TEXT REFERENCES programs(id) ON DELETE SET NULL,
  position INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  listed INTEGER NOT NULL DEFAULT 1,
  CHECK (deload_week IS NULL OR deload_week <= weeks),
  UNIQUE (user_id, client_request_id)
);

INSERT INTO programs (id, user_id, client_request_id, title, description, experience, equipment,
  sessions_per_week, weeks, deload_week, deload_load_percent, next_program_id, position,
  created_at, updated_at, listed)
SELECT id, user_id, client_request_id, title, description, experience, equipment,
  sessions_per_week, weeks, deload_week, deload_load_percent, next_program_id, position,
  created_at, updated_at, listed FROM programs_backup;

DROP TABLE programs_backup;

CREATE INDEX idx_programs_user ON programs (user_id);
CREATE INDEX idx_programs_next ON programs (next_program_id);

-- Built-in single workouts to start directly. Uniform sets like program_exercises; categories is a
-- JSON array of category ids, the first one is the section the apps show it in.
CREATE TABLE ready_workouts (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  description TEXT,
  categories TEXT NOT NULL DEFAULT '[]',
  position INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE ready_workout_exercises (
  id TEXT PRIMARY KEY,
  workout_id TEXT NOT NULL REFERENCES ready_workouts(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id),
  position INTEGER NOT NULL,
  sets INTEGER NOT NULL CHECK (sets BETWEEN 1 AND 20),
  reps INTEGER NOT NULL CHECK (reps BETWEEN 1 AND 100),
  rest_seconds INTEGER NOT NULL DEFAULT 60,
  duration_s INTEGER,
  UNIQUE (workout_id, position)
);
CREATE INDEX idx_ready_workout_exercises_exercise ON ready_workout_exercises (exercise_id);

CREATE TABLE ready_workout_translations (
  workout_id TEXT NOT NULL REFERENCES ready_workouts(id) ON DELETE CASCADE,
  locale TEXT NOT NULL CHECK (locale IN ('en', 'es')),
  title TEXT NOT NULL CHECK (length(trim(title)) > 0),
  description TEXT,
  PRIMARY KEY (workout_id, locale)
) WITHOUT ROWID;

-- Three bodyweight-only programs (1x, 2x, 3x) after the existing sixteen. Bodyweight lifts use
-- double progression without load, like pushups in the dumbbell programs; holds have no rule.
INSERT INTO programs (id, user_id, client_request_id, title, description, experience, equipment,
  sessions_per_week, weeks, deload_week, deload_load_percent, next_program_id, position, created_at,
  updated_at) VALUES
  ('zuhause-ganzkoerper-1', NULL, NULL, 'Zuhause Ganzkörper 1×', 'Ein Ganzkörper-Training pro Woche nur mit Körpergewicht, ohne Geräte. Wiederholungen steigen Woche für Woche. Ein Tag ist ein guter Anfang; zwei bringen mehr, wenn du Zeit hast.', 'beginner', 'home', 1, 8, NULL, 70, 'zuhause-ganzkoerper-2', 17, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-ganzkoerper-2', NULL, NULL, 'Zuhause Ganzkörper 2×', 'Zwei Ganzkörper-Trainings im Wechsel, zweimal pro Woche, nur mit Körpergewicht. Für Step-ups reicht eine Treppenstufe. Wiederholungen steigen jede Einheit.', 'beginner', 'home', 2, 8, NULL, 70, 'zuhause-ganzkoerper-3', 18, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-ganzkoerper-3', NULL, NULL, 'Zuhause Ganzkörper 3×', 'Zwei Ganzkörper-Trainings im Wechsel, dreimal pro Woche, nur mit Körpergewicht. Schwerere Varianten und mehr Sätze für alle, die zuhause weiterkommen wollen. Für Bankdips reicht eine stabile Stuhl- oder Sofakante.', 'intermediate', 'home', 3, 8, NULL, 70, 'kurzhantel-ganzkoerper-3', 19, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z')
ON CONFLICT (id) DO UPDATE SET title = excluded.title, description = excluded.description,
  experience = excluded.experience, equipment = excluded.equipment,
  sessions_per_week = excluded.sessions_per_week, weeks = excluded.weeks,
  deload_week = excluded.deload_week, next_program_id = excluded.next_program_id,
  position = excluded.position, updated_at = excluded.updated_at
WHERE programs.user_id IS NULL;

INSERT INTO program_workouts (id, program_id, position, title) VALUES
  ('zuhause-ganzkoerper-1:a', 'zuhause-ganzkoerper-1', 1, 'Zuhause Ganzkörper'),
  ('zuhause-ganzkoerper-2:a', 'zuhause-ganzkoerper-2', 1, 'Zuhause A'),
  ('zuhause-ganzkoerper-2:b', 'zuhause-ganzkoerper-2', 2, 'Zuhause B'),
  ('zuhause-ganzkoerper-3:a', 'zuhause-ganzkoerper-3', 1, 'Zuhause A'),
  ('zuhause-ganzkoerper-3:b', 'zuhause-ganzkoerper-3', 2, 'Zuhause B')
ON CONFLICT (id) DO UPDATE SET program_id = excluded.program_id, position = excluded.position, title = excluded.title;

INSERT INTO program_exercises (id, workout_id, exercise_id, position, sets, reps, rest_seconds,
  duration_s, main, progression, notes) VALUES
  ('zuhause-ganzkoerper-1:a:1', 'zuhause-ganzkoerper-1:a', 'bodyweight-squat', 1, 3, 12, 90, NULL, 1, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-1:a:2', 'zuhause-ganzkoerper-1:a', 'incline-push-up', 2, 3, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-1:a:3', 'zuhause-ganzkoerper-1:a', 'butt-lift-bridge', 3, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-1:a:4', 'zuhause-ganzkoerper-1:a', 'glute-kickback', 4, 2, 10, 60, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-1:a:5', 'zuhause-ganzkoerper-1:a', 'dead-bug', 5, 2, 8, 60, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-1:a:6', 'zuhause-ganzkoerper-1:a', 'plank', 6, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL),
  ('zuhause-ganzkoerper-2:a:1', 'zuhause-ganzkoerper-2:a', 'bodyweight-squat', 1, 3, 12, 90, NULL, 1, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:a:2', 'zuhause-ganzkoerper-2:a', 'incline-push-up', 2, 3, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:a:3', 'zuhause-ganzkoerper-2:a', 'butt-lift-bridge', 3, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:a:4', 'zuhause-ganzkoerper-2:a', 'dead-bug', 4, 2, 8, 60, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:a:5', 'zuhause-ganzkoerper-2:a', 'plank', 5, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL),
  ('zuhause-ganzkoerper-2:b:1', 'zuhause-ganzkoerper-2:b', 'step-up-with-knee-raise', 1, 3, 8, 90, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:b:2', 'zuhause-ganzkoerper-2:b', 'pushups', 2, 3, 6, 90, NULL, 0, '{"kind":"double","rep_min":6,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:b:3', 'zuhause-ganzkoerper-2:b', 'single-leg-glute-bridge', 3, 3, 8, 60, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:b:4', 'zuhause-ganzkoerper-2:b', 'reverse-crunch', 4, 3, 10, 60, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-2:b:5', 'zuhause-ganzkoerper-2:b', 'side-bridge', 5, 2, 1, 45, 20, 0, '{"kind":"none"}', NULL),
  ('zuhause-ganzkoerper-3:a:1', 'zuhause-ganzkoerper-3:a', 'bodyweight-squat', 1, 4, 15, 90, NULL, 1, '{"kind":"double","rep_min":15,"rep_max":25,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:a:2', 'zuhause-ganzkoerper-3:a', 'pushups', 2, 4, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:a:3', 'zuhause-ganzkoerper-3:a', 'single-leg-glute-bridge', 3, 3, 10, 60, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:a:4', 'zuhause-ganzkoerper-3:a', 'bench-dips', 4, 3, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:a:5', 'zuhause-ganzkoerper-3:a', 'plank', 5, 3, 1, 60, 45, 0, '{"kind":"none"}', NULL),
  ('zuhause-ganzkoerper-3:b:1', 'zuhause-ganzkoerper-3:b', 'step-up-with-knee-raise', 1, 3, 10, 90, NULL, 1, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:b:2', 'zuhause-ganzkoerper-3:b', 'push-ups-with-feet-elevated', 2, 3, 6, 90, NULL, 0, '{"kind":"double","rep_min":6,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:b:3', 'zuhause-ganzkoerper-3:b', 'butt-lift-bridge', 3, 3, 15, 60, NULL, 0, '{"kind":"double","rep_min":15,"rep_max":25,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:b:4', 'zuhause-ganzkoerper-3:b', 'glute-kickback', 4, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:b:5', 'zuhause-ganzkoerper-3:b', 'reverse-crunch', 5, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-ganzkoerper-3:b:6', 'zuhause-ganzkoerper-3:b', 'side-bridge', 6, 3, 1, 45, 30, 0, '{"kind":"none"}', NULL)
ON CONFLICT (id) DO UPDATE SET exercise_id = excluded.exercise_id, position = excluded.position,
  sets = excluded.sets, reps = excluded.reps, rest_seconds = excluded.rest_seconds,
  duration_s = excluded.duration_s, main = excluded.main, progression = excluded.progression, notes = excluded.notes;

INSERT INTO program_translations (program_id, locale, title, description) VALUES
  ('zuhause-ganzkoerper-1', 'en', 'Home Full Body 1×', 'One full-body workout a week with bodyweight only, no equipment. Reps go up week by week. One day is a good start; two bring more if you have time.'),
  ('zuhause-ganzkoerper-1', 'es', 'Cuerpo completo en casa 1×', 'Un entrenamiento de cuerpo completo por semana solo con el peso corporal, sin material. Las repeticiones suben semana a semana. Un día es un buen comienzo; dos dan más si tienes tiempo.'),
  ('zuhause-ganzkoerper-2', 'en', 'Home Full Body 2×', 'Two full-body workouts in rotation, twice a week, bodyweight only. A stair step is enough for step-ups. Reps go up every session.'),
  ('zuhause-ganzkoerper-2', 'es', 'Cuerpo completo en casa 2×', 'Dos entrenamientos de cuerpo completo que se alternan, dos veces por semana, solo con el peso corporal. Para los step-ups basta un escalón. Las repeticiones suben en cada sesión.'),
  ('zuhause-ganzkoerper-3', 'en', 'Home Full Body 3×', 'Two full-body workouts in rotation, three times a week, bodyweight only. Harder variations and more sets for getting further at home. A sturdy chair or sofa edge works for bench dips.'),
  ('zuhause-ganzkoerper-3', 'es', 'Cuerpo completo en casa 3×', 'Dos entrenamientos de cuerpo completo que se alternan, tres veces por semana, solo con el peso corporal. Variantes más duras y más series para avanzar en casa. Para los fondos basta el borde de una silla o sofá estable.')
ON CONFLICT (program_id, locale) DO UPDATE SET title = excluded.title, description = excluded.description;

INSERT INTO program_workout_translations (workout_id, locale, title) VALUES
  ('zuhause-ganzkoerper-1:a', 'en', 'Home Full Body'),
  ('zuhause-ganzkoerper-1:a', 'es', 'Cuerpo completo en casa'),
  ('zuhause-ganzkoerper-2:a', 'en', 'Home A'),
  ('zuhause-ganzkoerper-2:a', 'es', 'Casa A'),
  ('zuhause-ganzkoerper-2:b', 'en', 'Home B'),
  ('zuhause-ganzkoerper-2:b', 'es', 'Casa B'),
  ('zuhause-ganzkoerper-3:a', 'en', 'Home A'),
  ('zuhause-ganzkoerper-3:a', 'es', 'Casa A'),
  ('zuhause-ganzkoerper-3:b', 'en', 'Home B'),
  ('zuhause-ganzkoerper-3:b', 'es', 'Casa B')
ON CONFLICT (workout_id, locale) DO UPDATE SET title = excluded.title;

INSERT INTO ready_workouts (id, title, description, categories, position, created_at, updated_at) VALUES
  ('zuhause-ganzkoerper-15', 'Zuhause Ganzkörper 15 min', 'Fünf Übungen für den ganzen Körper, ohne Geräte.', '["home","full_body"]', 1, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-beine-po-15', 'Beine & Po 15 min', 'Beine und Gesäß ohne Geräte.', '["home","lower_body"]', 2, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-oberkoerper-15', 'Oberkörper 15 min', 'Brust, Schultern und Arme mit Liegestütz-Varianten. Für Bankdips reicht eine stabile Stuhlkante.', '["home","upper_body"]', 3, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-core-10', 'Core 10 min', 'Bauch und Rumpf in zehn Minuten.', '["home","core"]', 4, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-ganzkoerper-30', 'Zuhause Ganzkörper 30 min', 'Die längere Einheit für den ganzen Körper, ohne Geräte.', '["home","full_body"]', 5, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z')
ON CONFLICT (id) DO UPDATE SET title = excluded.title, description = excluded.description,
  categories = excluded.categories, position = excluded.position, updated_at = excluded.updated_at;

INSERT INTO ready_workout_exercises (id, workout_id, exercise_id, position, sets, reps, rest_seconds, duration_s) VALUES
  ('zuhause-ganzkoerper-15:1', 'zuhause-ganzkoerper-15', 'bodyweight-squat', 1, 3, 12, 30, NULL),
  ('zuhause-ganzkoerper-15:2', 'zuhause-ganzkoerper-15', 'incline-push-up', 2, 3, 10, 30, NULL),
  ('zuhause-ganzkoerper-15:3', 'zuhause-ganzkoerper-15', 'butt-lift-bridge', 3, 3, 12, 30, NULL),
  ('zuhause-ganzkoerper-15:4', 'zuhause-ganzkoerper-15', 'dead-bug', 4, 2, 8, 30, NULL),
  ('zuhause-ganzkoerper-15:5', 'zuhause-ganzkoerper-15', 'plank', 5, 2, 1, 30, 30),
  ('zuhause-beine-po-15:1', 'zuhause-beine-po-15', 'bodyweight-squat', 1, 3, 15, 30, NULL),
  ('zuhause-beine-po-15:2', 'zuhause-beine-po-15', 'single-leg-glute-bridge', 2, 3, 10, 30, NULL),
  ('zuhause-beine-po-15:3', 'zuhause-beine-po-15', 'glute-kickback', 3, 3, 12, 20, NULL),
  ('zuhause-beine-po-15:4', 'zuhause-beine-po-15', 'butt-lift-bridge', 4, 2, 15, 30, NULL),
  ('zuhause-beine-po-15:5', 'zuhause-beine-po-15', 'leg-lift', 5, 2, 12, 20, NULL),
  ('zuhause-oberkoerper-15:1', 'zuhause-oberkoerper-15', 'incline-push-up', 1, 3, 10, 30, NULL),
  ('zuhause-oberkoerper-15:2', 'zuhause-oberkoerper-15', 'pushups', 2, 3, 8, 45, NULL),
  ('zuhause-oberkoerper-15:3', 'zuhause-oberkoerper-15', 'bench-dips', 3, 3, 10, 30, NULL),
  ('zuhause-oberkoerper-15:4', 'zuhause-oberkoerper-15', 'push-up-to-side-plank', 4, 2, 6, 30, NULL),
  ('zuhause-oberkoerper-15:5', 'zuhause-oberkoerper-15', 'side-bridge', 5, 2, 1, 20, 20),
  ('zuhause-core-10:1', 'zuhause-core-10', 'dead-bug', 1, 2, 10, 20, NULL),
  ('zuhause-core-10:2', 'zuhause-core-10', 'reverse-crunch', 2, 2, 12, 20, NULL),
  ('zuhause-core-10:3', 'zuhause-core-10', 'plank', 3, 2, 1, 20, 30),
  ('zuhause-core-10:4', 'zuhause-core-10', 'side-bridge', 4, 2, 1, 15, 20),
  ('zuhause-core-10:5', 'zuhause-core-10', 'russian-twist', 5, 2, 16, 20, NULL),
  ('zuhause-ganzkoerper-30:1', 'zuhause-ganzkoerper-30', 'bodyweight-squat', 1, 3, 15, 45, NULL),
  ('zuhause-ganzkoerper-30:2', 'zuhause-ganzkoerper-30', 'pushups', 2, 3, 10, 60, NULL),
  ('zuhause-ganzkoerper-30:3', 'zuhause-ganzkoerper-30', 'single-leg-glute-bridge', 3, 3, 10, 45, NULL),
  ('zuhause-ganzkoerper-30:4', 'zuhause-ganzkoerper-30', 'bench-dips', 4, 3, 10, 45, NULL),
  ('zuhause-ganzkoerper-30:5', 'zuhause-ganzkoerper-30', 'butt-lift-bridge', 5, 3, 15, 45, NULL),
  ('zuhause-ganzkoerper-30:6', 'zuhause-ganzkoerper-30', 'dead-bug', 6, 2, 10, 30, NULL),
  ('zuhause-ganzkoerper-30:7', 'zuhause-ganzkoerper-30', 'plank', 7, 3, 1, 30, 30)
ON CONFLICT (id) DO UPDATE SET exercise_id = excluded.exercise_id, position = excluded.position,
  sets = excluded.sets, reps = excluded.reps, rest_seconds = excluded.rest_seconds, duration_s = excluded.duration_s;

INSERT INTO ready_workout_translations (workout_id, locale, title, description) VALUES
  ('zuhause-ganzkoerper-15', 'en', 'Home Full Body 15 min', 'Five exercises for the whole body, no equipment.'),
  ('zuhause-ganzkoerper-15', 'es', 'Cuerpo completo en casa 15 min', 'Cinco ejercicios para todo el cuerpo, sin material.'),
  ('zuhause-beine-po-15', 'en', 'Legs & Glutes 15 min', 'Legs and glutes, no equipment.'),
  ('zuhause-beine-po-15', 'es', 'Piernas y glúteos 15 min', 'Piernas y glúteos sin material.'),
  ('zuhause-oberkoerper-15', 'en', 'Upper Body 15 min', 'Chest, shoulders and arms with push-up variations. A sturdy chair edge works for dips.'),
  ('zuhause-oberkoerper-15', 'es', 'Tren superior 15 min', 'Pecho, hombros y brazos con variantes de flexiones. Para los fondos basta el borde de una silla estable.'),
  ('zuhause-core-10', 'en', 'Core 10 min', 'Abs and trunk in ten minutes.'),
  ('zuhause-core-10', 'es', 'Core 10 min', 'Abdomen y tronco en diez minutos.'),
  ('zuhause-ganzkoerper-30', 'en', 'Home Full Body 30 min', 'The longer full-body session, no equipment.'),
  ('zuhause-ganzkoerper-30', 'es', 'Cuerpo completo en casa 30 min', 'La sesión larga de cuerpo completo, sin material.')
ON CONFLICT (workout_id, locale) DO UPDATE SET title = excluded.title, description = excluded.description;

-- Level 2 (ADR-037): band and kettlebell programs and workouts. requires names the equipment,
-- so they only show to users who have it. Kettlebell steps go up 4 kg, bands by reps.
INSERT INTO programs (id, user_id, client_request_id, title, description, experience, equipment,
  sessions_per_week, weeks, deload_week, deload_load_percent, next_program_id, position, created_at,
  updated_at) VALUES
  ('zuhause-band-2', NULL, NULL, 'Zuhause mit Band 2×', 'Zwei Ganzkörper-Trainings im Wechsel, zweimal pro Woche, mit Widerstandsband und Körpergewicht. Das Band wird unter die Füße gestellt, ein Anker an Tür oder Pfosten ist nicht nötig. Wiederholungen steigen jede Einheit; ist das Ende erreicht, nimm ein stärkeres Band.', 'beginner', 'home', 2, 8, NULL, 70, 'zuhause-band-3', 20, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-band-3', NULL, NULL, 'Zuhause mit Band 3×', 'Zwei Ganzkörper-Trainings im Wechsel, dreimal pro Woche, mit Widerstandsband und Körpergewicht. Mehr Sätze und schwerere Varianten für alle, die zuhause weiterkommen wollen. Ist das Ende der Wiederholungen erreicht, nimm ein stärkeres Band.', 'intermediate', 'home', 3, 8, NULL, 70, 'kettlebell-ganzkoerper-2', 21, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('kettlebell-ganzkoerper-2', NULL, NULL, 'Kettlebell Ganzkörper 2×', 'Zwei Ganzkörper-Trainings im Wechsel, zweimal pro Woche, mit einer Kettlebell und Körpergewicht. Erst mehr Wiederholungen, dann die nächste Kettlebell (meist 4 kg schwerer). Einarmige Übungen gelten pro Seite.', 'beginner', 'home', 2, 8, NULL, 70, 'kurzhantel-ganzkoerper-3', 22, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z')
ON CONFLICT (id) DO UPDATE SET title = excluded.title, description = excluded.description,
  experience = excluded.experience, equipment = excluded.equipment,
  sessions_per_week = excluded.sessions_per_week, weeks = excluded.weeks,
  deload_week = excluded.deload_week, next_program_id = excluded.next_program_id,
  position = excluded.position, updated_at = excluded.updated_at
WHERE programs.user_id IS NULL;

INSERT INTO program_workouts (id, program_id, position, title) VALUES
  ('zuhause-band-2:a', 'zuhause-band-2', 1, 'Band A'),
  ('zuhause-band-2:b', 'zuhause-band-2', 2, 'Band B'),
  ('zuhause-band-3:a', 'zuhause-band-3', 1, 'Band A'),
  ('zuhause-band-3:b', 'zuhause-band-3', 2, 'Band B'),
  ('kettlebell-ganzkoerper-2:a', 'kettlebell-ganzkoerper-2', 1, 'Kettlebell A'),
  ('kettlebell-ganzkoerper-2:b', 'kettlebell-ganzkoerper-2', 2, 'Kettlebell B')
ON CONFLICT (id) DO UPDATE SET program_id = excluded.program_id, position = excluded.position, title = excluded.title;

INSERT INTO program_exercises (id, workout_id, exercise_id, position, sets, reps, rest_seconds,
  duration_s, main, progression, notes) VALUES
  ('zuhause-band-2:a:1', 'zuhause-band-2:a', 'squats-with-bands', 1, 3, 12, 90, NULL, 1, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:a:2', 'zuhause-band-2:a', 'incline-push-up', 2, 3, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:a:3', 'zuhause-band-2:a', 'upright-row-with-bands', 3, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:a:4', 'zuhause-band-2:a', 'butt-lift-bridge', 4, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:a:5', 'zuhause-band-2:a', 'plank', 5, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL),
  ('zuhause-band-2:b:1', 'zuhause-band-2:b', 'band-good-morning', 1, 3, 12, 90, NULL, 1, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:b:2', 'zuhause-band-2:b', 'shoulder-press-with-bands', 2, 3, 10, 90, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:b:3', 'zuhause-band-2:b', 'band-pull-apart', 3, 3, 15, 60, NULL, 0, '{"kind":"double","rep_min":15,"rep_max":25,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:b:4', 'zuhause-band-2:b', 'monster-walk', 4, 2, 10, 60, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-2:b:5', 'zuhause-band-2:b', 'dead-bug', 5, 2, 8, 60, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:a:1', 'zuhause-band-3:a', 'squats-with-bands', 1, 4, 15, 90, NULL, 1, '{"kind":"double","rep_min":15,"rep_max":25,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:a:2', 'zuhause-band-3:a', 'pushups', 2, 4, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:a:3', 'zuhause-band-3:a', 'upright-row-with-bands', 3, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:a:4', 'zuhause-band-3:a', 'single-leg-glute-bridge', 4, 3, 10, 60, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:a:5', 'zuhause-band-3:a', 'lateral-raise-with-bands', 5, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:a:6', 'zuhause-band-3:a', 'plank', 6, 3, 1, 60, 45, 0, '{"kind":"none"}', NULL),
  ('zuhause-band-3:b:1', 'zuhause-band-3:b', 'band-good-morning', 1, 4, 12, 90, NULL, 1, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:b:2', 'zuhause-band-3:b', 'shoulder-press-with-bands', 2, 4, 10, 90, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:b:3', 'zuhause-band-3:b', 'band-pull-apart', 3, 3, 15, 60, NULL, 0, '{"kind":"double","rep_min":15,"rep_max":25,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:b:4', 'zuhause-band-3:b', 'step-up-with-knee-raise', 4, 3, 10, 60, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:b:5', 'zuhause-band-3:b', 'calf-raises-with-bands', 5, 3, 15, 60, NULL, 0, '{"kind":"double","rep_min":15,"rep_max":25,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('zuhause-band-3:b:6', 'zuhause-band-3:b', 'side-bridge', 6, 3, 1, 45, 30, 0, '{"kind":"none"}', NULL),
  ('kettlebell-ganzkoerper-2:a:1', 'kettlebell-ganzkoerper-2:a', 'goblet-squat', 1, 3, 8, 90, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":4,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:a:2', 'kettlebell-ganzkoerper-2:a', 'one-arm-kettlebell-floor-press', 2, 3, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":4,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:a:3', 'kettlebell-ganzkoerper-2:a', 'one-arm-kettlebell-row', 3, 3, 8, 90, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":4,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:a:4', 'kettlebell-ganzkoerper-2:a', 'butt-lift-bridge', 4, 3, 12, 60, NULL, 0, '{"kind":"double","rep_min":12,"rep_max":20,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:a:5', 'kettlebell-ganzkoerper-2:a', 'plank', 5, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL),
  ('kettlebell-ganzkoerper-2:b:1', 'kettlebell-ganzkoerper-2:b', 'one-arm-kettlebell-swings', 1, 3, 10, 90, NULL, 1, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":4,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:b:2', 'kettlebell-ganzkoerper-2:b', 'one-arm-kettlebell-military-press-to-the-side', 2, 3, 6, 90, NULL, 0, '{"kind":"double","rep_min":6,"rep_max":10,"increment_kg":4,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:b:3', 'kettlebell-ganzkoerper-2:b', 'kettlebell-one-legged-deadlift', 3, 3, 6, 90, NULL, 0, '{"kind":"double","rep_min":6,"rep_max":10,"increment_kg":4,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:b:4', 'kettlebell-ganzkoerper-2:b', 'pushups', 4, 3, 6, 90, NULL, 0, '{"kind":"double","rep_min":6,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('kettlebell-ganzkoerper-2:b:5', 'kettlebell-ganzkoerper-2:b', 'dead-bug', 5, 2, 8, 60, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL)
ON CONFLICT (id) DO UPDATE SET exercise_id = excluded.exercise_id, position = excluded.position,
  sets = excluded.sets, reps = excluded.reps, rest_seconds = excluded.rest_seconds,
  duration_s = excluded.duration_s, main = excluded.main, progression = excluded.progression, notes = excluded.notes;

INSERT INTO program_translations (program_id, locale, title, description) VALUES
  ('zuhause-band-2', 'en', 'Home with Band 2×', 'Two full-body workouts in rotation, twice a week, with a resistance band and bodyweight. You stand on the band, no door anchor needed. Reps go up every session; at the top, switch to a stronger band.'),
  ('zuhause-band-2', 'es', 'En casa con banda 2×', 'Dos entrenamientos de cuerpo completo que se alternan, dos veces por semana, con banda elástica y peso corporal. Pisas la banda, no hace falta anclaje. Las repeticiones suben en cada sesión; al llegar arriba, usa una banda más fuerte.'),
  ('zuhause-band-3', 'en', 'Home with Band 3×', 'Two full-body workouts in rotation, three times a week, with a resistance band and bodyweight. More sets and harder variations for getting further at home. At the top of the reps, switch to a stronger band.'),
  ('zuhause-band-3', 'es', 'En casa con banda 3×', 'Dos entrenamientos de cuerpo completo que se alternan, tres veces por semana, con banda elástica y peso corporal. Más series y variantes más duras para avanzar en casa. Al llegar al máximo de repeticiones, usa una banda más fuerte.'),
  ('kettlebell-ganzkoerper-2', 'en', 'Kettlebell Full Body 2×', 'Two full-body workouts in rotation, twice a week, with one kettlebell and bodyweight. First more reps, then the next kettlebell (usually 4 kg heavier). One-arm exercises count per side.'),
  ('kettlebell-ganzkoerper-2', 'es', 'Kettlebell cuerpo completo 2×', 'Dos entrenamientos de cuerpo completo que se alternan, dos veces por semana, con una kettlebell y peso corporal. Primero más repeticiones, luego la siguiente kettlebell (normalmente 4 kg más). Los ejercicios a un brazo cuentan por lado.')
ON CONFLICT (program_id, locale) DO UPDATE SET title = excluded.title, description = excluded.description;

INSERT INTO program_workout_translations (workout_id, locale, title) VALUES
  ('zuhause-band-2:a', 'en', 'Band A'),
  ('zuhause-band-2:a', 'es', 'Banda A'),
  ('zuhause-band-2:b', 'en', 'Band B'),
  ('zuhause-band-2:b', 'es', 'Banda B'),
  ('zuhause-band-3:a', 'en', 'Band A'),
  ('zuhause-band-3:a', 'es', 'Banda A'),
  ('zuhause-band-3:b', 'en', 'Band B'),
  ('zuhause-band-3:b', 'es', 'Banda B'),
  ('kettlebell-ganzkoerper-2:a', 'en', 'Kettlebell A'),
  ('kettlebell-ganzkoerper-2:a', 'es', 'Kettlebell A'),
  ('kettlebell-ganzkoerper-2:b', 'en', 'Kettlebell B'),
  ('kettlebell-ganzkoerper-2:b', 'es', 'Kettlebell B')
ON CONFLICT (workout_id, locale) DO UPDATE SET title = excluded.title;

INSERT INTO ready_workouts (id, title, description, categories, position, created_at, updated_at) VALUES
  ('zuhause-band-15', 'Band Ganzkörper 15 min', 'Ganzkörper mit Widerstandsband, ohne Anker.', '["home","full_body"]', 6, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z'),
  ('zuhause-kettlebell-15', 'Kettlebell Ganzkörper 15 min', 'Ganzkörper mit einer Kettlebell. Einarmige Übungen gelten pro Seite.', '["home","full_body"]', 7, '2026-12-19T12:00:00.000Z', '2026-12-19T12:00:00.000Z')
ON CONFLICT (id) DO UPDATE SET title = excluded.title, description = excluded.description,
  categories = excluded.categories, position = excluded.position, updated_at = excluded.updated_at;

INSERT INTO ready_workout_exercises (id, workout_id, exercise_id, position, sets, reps, rest_seconds, duration_s) VALUES
  ('zuhause-band-15:1', 'zuhause-band-15', 'squats-with-bands', 1, 3, 12, 30, NULL),
  ('zuhause-band-15:2', 'zuhause-band-15', 'shoulder-press-with-bands', 2, 3, 10, 30, NULL),
  ('zuhause-band-15:3', 'zuhause-band-15', 'upright-row-with-bands', 3, 3, 12, 30, NULL),
  ('zuhause-band-15:4', 'zuhause-band-15', 'band-pull-apart', 4, 2, 15, 30, NULL),
  ('zuhause-band-15:5', 'zuhause-band-15', 'band-good-morning', 5, 2, 12, 30, NULL),
  ('zuhause-kettlebell-15:1', 'zuhause-kettlebell-15', 'goblet-squat', 1, 3, 10, 30, NULL),
  ('zuhause-kettlebell-15:2', 'zuhause-kettlebell-15', 'one-arm-kettlebell-swings', 2, 3, 10, 30, NULL),
  ('zuhause-kettlebell-15:3', 'zuhause-kettlebell-15', 'one-arm-kettlebell-row', 3, 2, 8, 30, NULL),
  ('zuhause-kettlebell-15:4', 'zuhause-kettlebell-15', 'one-arm-kettlebell-floor-press', 4, 2, 8, 30, NULL),
  ('zuhause-kettlebell-15:5', 'zuhause-kettlebell-15', 'plank', 5, 2, 1, 30, 30)
ON CONFLICT (id) DO UPDATE SET exercise_id = excluded.exercise_id, position = excluded.position,
  sets = excluded.sets, reps = excluded.reps, rest_seconds = excluded.rest_seconds, duration_s = excluded.duration_s;

INSERT INTO ready_workout_translations (workout_id, locale, title, description) VALUES
  ('zuhause-band-15', 'en', 'Band Full Body 15 min', 'Full body with a resistance band, no anchor.'),
  ('zuhause-band-15', 'es', 'Cuerpo completo con banda 15 min', 'Cuerpo completo con banda elástica, sin anclaje.'),
  ('zuhause-kettlebell-15', 'en', 'Kettlebell Full Body 15 min', 'Full body with one kettlebell. One-arm exercises count per side.'),
  ('zuhause-kettlebell-15', 'es', 'Kettlebell cuerpo completo 15 min', 'Cuerpo completo con una kettlebell. Los ejercicios a un brazo cuentan por lado.')
ON CONFLICT (workout_id, locale) DO UPDATE SET title = excluded.title, description = excluded.description;
