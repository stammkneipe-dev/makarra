-- Set types, RPE and RIR (issue #288). Additive: every old app keeps sending the fields it knows,
-- the defaults make its sets normal sets with no effort rating. Old app versions ignore the new
-- keys; a new set type is a value in a string column, not a new column.
ALTER TABLE sets ADD COLUMN set_type TEXT NOT NULL DEFAULT 'normal'
  CHECK (set_type IN ('normal', 'drop', 'failure', 'rest_pause'));

-- RPE 1 to 10, half steps allowed; RIR 0 to 10 (0 is failure). Both optional and independent:
-- a lifter may record either scale, or both.
ALTER TABLE sets ADD COLUMN rpe REAL
  CHECK (rpe IS NULL OR (rpe >= 1 AND rpe <= 10));
ALTER TABLE sets ADD COLUMN rir INTEGER
  CHECK (rir IS NULL OR (rir >= 0 AND rir <= 10));
