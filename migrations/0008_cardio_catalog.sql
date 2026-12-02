-- Six global cardio exercises for warm-ups and intervals inside a strength session (ADR-005).
-- Hand-written, not generated: scripts/seed-exercises.mjs only writes 0002 and 0005 and never
-- deletes rows. Re-running this changes nothing, and a custom exercise with the same id stays.
INSERT INTO exercises (id, user_id, name, muscle_group, kind, video_url, created_at, name_de,
  instructions, instructions_de, image_count) VALUES
  ('rowing-machine', NULL, 'Rowing Machine', 'cardio', 'cardio', NULL, '2026-12-02T00:00:00.000Z',
    'Rudergerät', '["Row easily at a steady stroke rate."]',
    '["Rudere locker im gleichmäßigen Takt."]', 0),
  ('stationary-bike', NULL, 'Stationary Bike', 'cardio', 'cardio', NULL, '2026-12-02T00:00:00.000Z',
    'Fahrradergometer', '["Pedal easily at a steady cadence."]',
    '["Tritt locker mit gleichmäßiger Trittfrequenz."]', 0),
  ('treadmill', NULL, 'Treadmill', 'cardio', 'cardio', NULL, '2026-12-02T00:00:00.000Z',
    'Laufband', '["Walk or jog at an easy, even pace."]',
    '["Geh oder lauf locker in gleichmäßigem Tempo."]', 0),
  ('elliptical', NULL, 'Elliptical', 'cardio', 'cardio', NULL, '2026-12-02T00:00:00.000Z',
    'Crosstrainer', '["Move arms and legs together in a smooth, even rhythm."]',
    '["Beweg Arme und Beine gemeinsam in einem ruhigen, gleichmäßigen Rhythmus."]', 0),
  ('stair-climber', NULL, 'Stair Climber', 'cardio', 'cardio', NULL, '2026-12-02T00:00:00.000Z',
    'Stepper', '["Step at an easy, even pace without leaning on the rails."]',
    '["Steig in ruhigem, gleichmäßigem Tempo, ohne dich auf die Griffe zu stützen."]', 0),
  ('jump-rope', NULL, 'Jump Rope', 'cardio', 'cardio', NULL, '2026-12-02T00:00:00.000Z',
    'Seilspringen', '["Jump lightly on the balls of your feet at a steady rhythm."]',
    '["Spring locker auf den Fußballen in gleichmäßigem Rhythmus."]', 0)
ON CONFLICT (id) DO UPDATE SET
  name = excluded.name,
  muscle_group = excluded.muscle_group,
  kind = excluded.kind,
  video_url = excluded.video_url,
  name_de = excluded.name_de,
  instructions = excluded.instructions,
  instructions_de = excluded.instructions_de,
  image_count = excluded.image_count
WHERE exercises.user_id IS NULL;
