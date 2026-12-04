-- Time sets (issue #93). measure says how a strength exercise's sets are counted: reps, or time,
-- where a set holds duration_s with reps 1 like a cardio interval (ADR-005) and an optional
-- weight. Cardio and bike keep reps; their kind already decides. ADD COLUMN keeps every row.
ALTER TABLE exercises ADD COLUMN measure TEXT NOT NULL DEFAULT 'reps'
  CHECK (measure IN ('reps', 'time') AND (measure = 'reps' OR kind = 'strength'));

-- Catalog holds: the instructions say hold for time or as long as you can.
UPDATE exercises SET measure = 'time' WHERE user_id IS NULL AND kind = 'strength' AND id IN (
  'plank',
  'side-bridge',
  'crucifix',
  'plate-pinch',
  'isometric-chest-squeezes',
  'isometric-neck-exercise-front-and-back',
  'isometric-neck-exercise-sides'
);

-- Sets logged and planned before: "30 WH" on a plank meant 30 s. reps above 1 become the seconds
-- held with reps 1, the rule the API applies to old apps (heldInput). Done plans stay as they were.
UPDATE sets SET duration_s = reps, reps = 1
  WHERE duration_s IS NULL AND reps > 1 AND session_exercise_id IN (SELECT se.id
    FROM session_exercises se JOIN exercises e ON e.id = se.exercise_id WHERE e.measure = 'time');

UPDATE template_sets SET duration_s = reps, reps = 1
  WHERE duration_s IS NULL AND reps > 1 AND template_exercise_id IN (SELECT te.id
    FROM template_exercises te JOIN exercises e ON e.id = te.exercise_id WHERE e.measure = 'time');

UPDATE plan_sets SET duration_s = reps, reps = 1
  WHERE duration_s IS NULL AND reps > 1 AND plan_exercise_id IN (SELECT pe.id
    FROM plan_exercises pe JOIN exercises e ON e.id = pe.exercise_id JOIN plans p ON p.id = pe.plan_id
    WHERE e.measure = 'time' AND p.status = 'planned');

-- Planned plank work sets from a program were 1 rep without a time; they target 30 s now.
UPDATE plan_sets SET duration_s = 30
  WHERE duration_s IS NULL AND warmup = 0 AND plan_exercise_id IN (SELECT pe.id
    FROM plan_exercises pe JOIN exercises e ON e.id = pe.exercise_id JOIN plans p ON p.id = pe.plan_id
    WHERE e.measure = 'time' AND p.status = 'planned');

-- Programs and running copies planned plank as 3 x 1 rep (built-in) or reps meaning seconds;
-- they now target the seconds, 30 s where only 1 rep was planned.
UPDATE program_exercises SET duration_s = CASE WHEN reps > 1 THEN reps ELSE 30 END, reps = 1
  WHERE duration_s IS NULL AND exercise_id IN (SELECT id FROM exercises WHERE measure = 'time');

UPDATE program_run_exercises SET duration_s = CASE WHEN reps > 1 THEN reps ELSE 30 END, reps = 1
  WHERE duration_s IS NULL AND exercise_id IN (SELECT id FROM exercises WHERE measure = 'time');
