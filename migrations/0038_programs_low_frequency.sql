-- Two- and one-day full-body programs for newcomers; new accounts now start with a target of two (src/db/users.ts).
-- Built-in programs only; re-running updates built-in rows. New programs lead the list for beginners.
UPDATE programs SET position = position + 4 WHERE user_id IS NULL AND position BETWEEN 1 AND 12;

INSERT INTO programs (id, user_id, client_request_id, title, description, experience, equipment,
  sessions_per_week, weeks, deload_week, deload_load_percent, next_program_id, position, created_at,
  updated_at) VALUES
  ('ganzkoerper-einsteiger-2', NULL, NULL, 'Ganzkörper Einsteiger 2×', 'Zwei Ganzkörper-Trainings im Wechsel, zweimal pro Woche. Wenige Grundübungen, jede Einheit etwas mehr Gewicht. Für den Einstieg, wenn zweimal die Woche realistisch ist.', 'beginner', 'gym', 2, 8, NULL, 70, 'ganzkoerper-einsteiger-3', 1, '2026-12-16T21:00:00.000Z', '2026-12-16T21:00:00.000Z'),
  ('ganzkoerper-einsteiger-1', NULL, NULL, 'Ganzkörper Start 1×', 'Ein Ganzkörper-Training pro Woche für volle Tage. Alle Hauptübungen in einer Einheit, Woche für Woche etwas mehr Gewicht. Ein Tag ist ein guter Anfang; zwei bringen mehr, wenn du Zeit hast.', 'beginner', 'gym', 1, 8, NULL, 70, 'ganzkoerper-einsteiger-2', 2, '2026-12-16T21:00:00.000Z', '2026-12-16T21:00:00.000Z'),
  ('kurzhantel-ganzkoerper-2', NULL, NULL, 'Kurzhantel Ganzkörper 2×', 'Zwei Ganzkörper-Trainings nur mit Kurzhanteln, zweimal pro Woche, ohne Bank. Gewichte gelten pro Hantel. Für den Einstieg, wenn zweimal die Woche realistisch ist.', 'beginner', 'dumbbells', 2, 8, NULL, 70, 'kurzhantel-ganzkoerper-3', 3, '2026-12-16T21:00:00.000Z', '2026-12-16T21:00:00.000Z'),
  ('kurzhantel-ganzkoerper-1', NULL, NULL, 'Kurzhantel Start 1×', 'Ein Ganzkörper-Training pro Woche nur mit Kurzhanteln, ohne Bank. Gewichte gelten pro Hantel. Ein Tag ist ein guter Anfang; zwei bringen mehr, wenn du Zeit hast.', 'beginner', 'dumbbells', 1, 8, NULL, 70, 'kurzhantel-ganzkoerper-2', 4, '2026-12-16T21:00:00.000Z', '2026-12-16T21:00:00.000Z')
ON CONFLICT (id) DO UPDATE SET
  title = excluded.title,
  description = excluded.description,
  experience = excluded.experience,
  equipment = excluded.equipment,
  sessions_per_week = excluded.sessions_per_week,
  weeks = excluded.weeks,
  deload_week = excluded.deload_week,
  deload_load_percent = excluded.deload_load_percent,
  next_program_id = excluded.next_program_id,
  position = excluded.position,
  updated_at = excluded.updated_at
WHERE programs.user_id IS NULL;

INSERT INTO program_workouts (id, program_id, position, title) VALUES
  ('ganzkoerper-einsteiger-2:a', 'ganzkoerper-einsteiger-2', 1, 'Ganzkörper A'),
  ('ganzkoerper-einsteiger-2:b', 'ganzkoerper-einsteiger-2', 2, 'Ganzkörper B'),
  ('ganzkoerper-einsteiger-1:a', 'ganzkoerper-einsteiger-1', 1, 'Ganzkörper'),
  ('kurzhantel-ganzkoerper-2:a', 'kurzhantel-ganzkoerper-2', 1, 'Kurzhantel A'),
  ('kurzhantel-ganzkoerper-2:b', 'kurzhantel-ganzkoerper-2', 2, 'Kurzhantel B'),
  ('kurzhantel-ganzkoerper-1:a', 'kurzhantel-ganzkoerper-1', 1, 'Kurzhantel')
ON CONFLICT (id) DO UPDATE SET program_id = excluded.program_id, position = excluded.position, title = excluded.title;

INSERT INTO program_exercises (id, workout_id, exercise_id, position, sets, reps, rest_seconds,
  duration_s, main, progression, notes) VALUES
  ('ganzkoerper-einsteiger-2:a:1', 'ganzkoerper-einsteiger-2:a', 'barbell-squat', 1, 3, 6, 180, NULL, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:a:2', 'ganzkoerper-einsteiger-2:a', 'barbell-bench-press-medium-grip', 2, 3, 6, 180, NULL, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:a:3', 'ganzkoerper-einsteiger-2:a', 'seated-cable-rows', 3, 3, 10, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:a:4', 'ganzkoerper-einsteiger-2:a', 'dumbbell-shoulder-press', 4, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:a:5', 'ganzkoerper-einsteiger-2:a', 'plank', 5, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL),
  ('ganzkoerper-einsteiger-2:b:1', 'ganzkoerper-einsteiger-2:b', 'romanian-deadlift', 1, 3, 8, 180, NULL, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:b:2', 'ganzkoerper-einsteiger-2:b', 'standing-military-press', 2, 3, 6, 180, NULL, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:b:3', 'ganzkoerper-einsteiger-2:b', 'wide-grip-lat-pulldown', 3, 3, 10, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:b:4', 'ganzkoerper-einsteiger-2:b', 'dumbbell-lunges', 4, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-2:b:5', 'ganzkoerper-einsteiger-2:b', 'hanging-leg-raise', 5, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-1:a:1', 'ganzkoerper-einsteiger-1:a', 'barbell-squat', 1, 3, 6, 180, NULL, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-1:a:2', 'ganzkoerper-einsteiger-1:a', 'barbell-bench-press-medium-grip', 2, 3, 6, 180, NULL, 1, '{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-1:a:3', 'ganzkoerper-einsteiger-1:a', 'seated-cable-rows', 3, 3, 10, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-1:a:4', 'ganzkoerper-einsteiger-1:a', 'romanian-deadlift', 4, 3, 8, 150, NULL, 1, '{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-1:a:5', 'ganzkoerper-einsteiger-1:a', 'standing-military-press', 5, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}', NULL),
  ('ganzkoerper-einsteiger-1:a:6', 'ganzkoerper-einsteiger-1:a', 'plank', 6, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL),
  ('kurzhantel-ganzkoerper-2:a:1', 'kurzhantel-ganzkoerper-2:a', 'goblet-squat', 1, 3, 8, 120, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:a:2', 'kurzhantel-ganzkoerper-2:a', 'dumbbell-floor-press', 2, 3, 8, 120, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:a:3', 'kurzhantel-ganzkoerper-2:a', 'one-arm-dumbbell-row', 3, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:a:4', 'kurzhantel-ganzkoerper-2:a', 'dumbbell-shoulder-press', 4, 2, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:a:5', 'kurzhantel-ganzkoerper-2:a', 'plank', 5, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL),
  ('kurzhantel-ganzkoerper-2:b:1', 'kurzhantel-ganzkoerper-2:b', 'dumbbell-lunges', 1, 3, 8, 120, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:b:2', 'kurzhantel-ganzkoerper-2:b', 'stiff-legged-dumbbell-deadlift', 2, 3, 8, 120, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:b:3', 'kurzhantel-ganzkoerper-2:b', 'pushups', 3, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":15,"increment_kg":0,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:b:4', 'kurzhantel-ganzkoerper-2:b', 'bent-over-two-dumbbell-row', 4, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-2:b:5', 'kurzhantel-ganzkoerper-2:b', 'hammer-curls', 5, 2, 10, 120, NULL, 0, '{"kind":"double","rep_min":10,"rep_max":15,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-1:a:1', 'kurzhantel-ganzkoerper-1:a', 'goblet-squat', 1, 3, 8, 120, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-1:a:2', 'kurzhantel-ganzkoerper-1:a', 'dumbbell-floor-press', 2, 3, 8, 120, NULL, 1, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-1:a:3', 'kurzhantel-ganzkoerper-1:a', 'one-arm-dumbbell-row', 3, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-1:a:4', 'kurzhantel-ganzkoerper-1:a', 'stiff-legged-dumbbell-deadlift', 4, 3, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-1:a:5', 'kurzhantel-ganzkoerper-1:a', 'dumbbell-shoulder-press', 5, 2, 8, 120, NULL, 0, '{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2,"deload_after":3,"deload_percent":10}', NULL),
  ('kurzhantel-ganzkoerper-1:a:6', 'kurzhantel-ganzkoerper-1:a', 'plank', 6, 3, 1, 60, 30, 0, '{"kind":"none"}', NULL)
ON CONFLICT (id) DO UPDATE SET exercise_id = excluded.exercise_id, position = excluded.position,
  sets = excluded.sets, reps = excluded.reps, rest_seconds = excluded.rest_seconds,
  duration_s = excluded.duration_s, main = excluded.main, progression = excluded.progression, notes = excluded.notes;

INSERT INTO program_translations (program_id, locale, title, description) VALUES
  ('ganzkoerper-einsteiger-2', 'en', 'Full Body Beginner 2×', 'Two full-body workouts in rotation, twice a week. A few compound lifts, a little more weight every session. For getting started when twice a week is realistic.'),
  ('ganzkoerper-einsteiger-2', 'es', 'Cuerpo completo para principiantes 2×', 'Dos entrenamientos de cuerpo completo que se alternan, dos veces por semana. Pocos ejercicios básicos y un poco más de peso en cada sesión. Para empezar cuando dos días por semana son realistas.'),
  ('ganzkoerper-einsteiger-1', 'en', 'Full Body Starter 1×', 'One full-body workout a week for busy weeks. All the main lifts in one session, a little more weight week by week. One day is a good start; two bring more if you have time.'),
  ('ganzkoerper-einsteiger-1', 'es', 'Cuerpo completo inicial 1×', 'Un entrenamiento de cuerpo completo a la semana para semanas con poco tiempo. Todos los ejercicios principales en una sesión y un poco más de peso cada semana. Un día es un buen comienzo; dos días dan más si tienes tiempo.'),
  ('kurzhantel-ganzkoerper-2', 'en', 'Dumbbell Full Body 2×', 'Two full-body workouts with dumbbells only, twice a week, no bench needed. Weights are per dumbbell. For getting started when twice a week is realistic.'),
  ('kurzhantel-ganzkoerper-2', 'es', 'Cuerpo completo con mancuernas 2×', 'Dos entrenamientos de cuerpo completo solo con mancuernas, dos veces por semana, sin banco. Los pesos son por mancuerna. Para empezar cuando dos días por semana son realistas.'),
  ('kurzhantel-ganzkoerper-1', 'en', 'Dumbbell Starter 1×', 'One full-body workout a week with dumbbells only, no bench needed. Weights are per dumbbell. One day is a good start; two bring more if you have time.'),
  ('kurzhantel-ganzkoerper-1', 'es', 'Mancuernas inicial 1×', 'Un entrenamiento de cuerpo completo a la semana solo con mancuernas, sin banco. Los pesos son por mancuerna. Un día es un buen comienzo; dos días dan más si tienes tiempo.')
ON CONFLICT (program_id, locale) DO UPDATE SET title = excluded.title, description = excluded.description;

INSERT INTO program_workout_translations (workout_id, locale, title) VALUES
  ('ganzkoerper-einsteiger-2:a', 'en', 'Full Body A'),
  ('ganzkoerper-einsteiger-2:a', 'es', 'Cuerpo completo A'),
  ('ganzkoerper-einsteiger-2:b', 'en', 'Full Body B'),
  ('ganzkoerper-einsteiger-2:b', 'es', 'Cuerpo completo B'),
  ('ganzkoerper-einsteiger-1:a', 'en', 'Full Body'),
  ('ganzkoerper-einsteiger-1:a', 'es', 'Cuerpo completo'),
  ('kurzhantel-ganzkoerper-2:a', 'en', 'Dumbbell A'),
  ('kurzhantel-ganzkoerper-2:a', 'es', 'Mancuernas A'),
  ('kurzhantel-ganzkoerper-2:b', 'en', 'Dumbbell B'),
  ('kurzhantel-ganzkoerper-2:b', 'es', 'Mancuernas B'),
  ('kurzhantel-ganzkoerper-1:a', 'en', 'Dumbbell'),
  ('kurzhantel-ganzkoerper-1:a', 'es', 'Mancuernas')
ON CONFLICT (workout_id, locale) DO UPDATE SET title = excluded.title;
