-- Supersets (ADR-012): entries of one session, plan, template, or program workout with the same
-- number form a group, in position order. NULL means no group. Program runs keep the numbers in
-- their workouts JSON copy, next to exercise_ids.
ALTER TABLE session_exercises ADD COLUMN superset INTEGER CHECK (superset BETWEEN 1 AND 15);
ALTER TABLE plan_exercises ADD COLUMN superset INTEGER CHECK (superset BETWEEN 1 AND 15);
ALTER TABLE template_exercises ADD COLUMN superset INTEGER CHECK (superset BETWEEN 1 AND 15);
ALTER TABLE program_exercises ADD COLUMN superset INTEGER CHECK (superset BETWEEN 1 AND 15);
