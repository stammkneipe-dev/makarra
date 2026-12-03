-- Own exercises (ADR-013). equipment and notes only on the user's own rows; archived_at hides an own
-- exercise from lists without touching sessions, plans, templates, or program runs. Catalog rows keep
-- NULL and cannot be archived. ADD COLUMN keeps every row and foreign key, unlike the 0007 rebuild.
ALTER TABLE exercises ADD COLUMN equipment TEXT CHECK (equipment IN
  ('barbell', 'dumbbell', 'kettlebell', 'cable', 'machine', 'bodyweight', 'band', 'other'));
ALTER TABLE exercises ADD COLUMN notes TEXT;
ALTER TABLE exercises ADD COLUMN archived_at TEXT CHECK (archived_at IS NULL OR user_id IS NOT NULL);

-- Own strength rows from before ADR-013 get the muscle their coarse group names, as muscleWeights'
-- fallback already counts them. arms, legs, and free text stay [] until the user picks a muscle.
UPDATE exercises SET muscles = json_array(json_object(
    'muscle', CASE muscle_group WHEN 'core' THEN 'abs' ELSE muscle_group END, 'role', 'primary'))
  WHERE user_id IS NOT NULL AND kind = 'strength' AND muscles = '[]'
    AND muscle_group IN ('chest', 'back', 'shoulders', 'core');
