-- App Review account with sample data. Not a migration; run by hand only:
--   wrangler d1 execute makarra --remote --file scripts/review-seed.sql
-- Idempotent: the user row and its api_tokens stay, everything else of the user is replaced, and
-- dates are relative to today, so a rerun before each submission keeps the data fresh. The ft_
-- token is minted separately (see the review checklist); no secret is in this file.
--
-- Review note (App Store Connect): "Settings > Konto > Code einlösen redeems promo codes that open
-- a link or add a training program. Test code: MAKARRA-REVIEW (opens makarra.stammkneipe.dev)."
-- The code lives in stammkneipe-billing (/admin, Codes), not in this database.

PRAGMA foreign_keys = ON;

INSERT OR IGNORE INTO users (id, email, created_at)
VALUES ('7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', 'review@stammkneipe.dev', '2026-12-04T00:00:00.000Z');

-- Cascades to session_exercises, sets, plan_exercises and plan_sets.
DELETE FROM sessions_data WHERE user_id = '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40';
DELETE FROM plans WHERE user_id = '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40';
DELETE FROM bodyweight WHERE user_id = '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40';
DELETE FROM profiles WHERE user_id = '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40';

INSERT INTO profiles (user_id, display_name, height_cm, weekly_strength_target, updated_at)
VALUES ('7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', 'App Review', 180, 3, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));

-- Three strength sessions, one ride, one swim.
INSERT INTO sessions_data (id, user_id, performed_on, type, notes, duration_min, distance_km, kcal,
  distance_m, pool_length_m, created_at, updated_at) VALUES
  ('review-s1', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-9 days'), 'strength', 'Beine', NULL, NULL, NULL, NULL, NULL,
    strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  ('review-s2', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-6 days'), 'strength', 'Oberkörper', NULL, NULL, NULL, NULL, NULL,
    strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  ('review-s3', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-2 days'), 'strength', NULL, NULL, NULL, NULL, NULL, NULL,
    strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  ('review-b1', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-4 days'), 'bike', 'Zwift', 45, 21.5, 420, NULL, NULL,
    strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  ('review-w1', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-1 days'), 'swim', NULL, 35, NULL, 310, 1500, 25,
    strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));

INSERT INTO session_exercises (id, session_id, exercise_id, position) VALUES
  ('review-s1-e1', 'review-s1', 'barbell-squat', 1),
  ('review-s1-e2', 'review-s1', 'barbell-deadlift', 2),
  ('review-s2-e1', 'review-s2', 'barbell-bench-press-medium-grip', 1),
  ('review-s2-e2', 'review-s2', 'pullups', 2),
  ('review-s3-e1', 'review-s3', 'barbell-squat', 1),
  ('review-s3-e2', 'review-s3', 'barbell-bench-press-medium-grip', 2);

INSERT INTO sets (id, session_exercise_id, set_number, reps, weight_kg) VALUES
  ('review-s1-e1-1', 'review-s1-e1', 1, 5, 80), ('review-s1-e1-2', 'review-s1-e1', 2, 5, 80),
  ('review-s1-e1-3', 'review-s1-e1', 3, 5, 80),
  ('review-s1-e2-1', 'review-s1-e2', 1, 5, 100), ('review-s1-e2-2', 'review-s1-e2', 2, 5, 100),
  ('review-s2-e1-1', 'review-s2-e1', 1, 8, 60), ('review-s2-e1-2', 'review-s2-e1', 2, 8, 60),
  ('review-s2-e1-3', 'review-s2-e1', 3, 7, 60),
  ('review-s2-e2-1', 'review-s2-e2', 1, 8, 0), ('review-s2-e2-2', 'review-s2-e2', 2, 6, 0),
  ('review-s3-e1-1', 'review-s3-e1', 1, 5, 82.5), ('review-s3-e1-2', 'review-s3-e1', 2, 5, 82.5),
  ('review-s3-e1-3', 'review-s3-e1', 3, 5, 82.5),
  ('review-s3-e2-1', 'review-s3-e2', 1, 8, 62.5), ('review-s3-e2-2', 'review-s3-e2', 2, 8, 62.5);

INSERT INTO bodyweight (id, user_id, measured_on, weight_kg, created_at) VALUES
  ('review-bw1', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-13 days'), 81.2, strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  ('review-bw2', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-9 days'), 80.9, strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  ('review-bw3', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-5 days'), 80.6, strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  ('review-bw4', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '-1 days'), 80.4, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));

-- One planned workout for tomorrow.
INSERT INTO plans (id, user_id, planned_on, title, notes, status, created_at, updated_at)
VALUES ('review-p1', '7e5a1b2c-4d3e-4f60-8a71-9b0c1d2e3f40', date('now', '+1 days'), 'Ganzkörper', NULL, 'planned',
  strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));

INSERT INTO plan_exercises (id, plan_id, exercise_id, position) VALUES
  ('review-p1-e1', 'review-p1', 'barbell-squat', 1),
  ('review-p1-e2', 'review-p1', 'barbell-bench-press-medium-grip', 2);

INSERT INTO plan_sets (id, plan_exercise_id, set_number, reps, weight_kg, rest_seconds) VALUES
  ('review-p1-e1-1', 'review-p1-e1', 1, 5, 85, 180), ('review-p1-e1-2', 'review-p1-e1', 2, 5, 85, 180),
  ('review-p1-e1-3', 'review-p1-e1', 3, 5, 85, 180),
  ('review-p1-e2-1', 'review-p1-e2', 1, 8, 62.5, 120), ('review-p1-e2-2', 'review-p1-e2', 2, 8, 62.5, 120);
