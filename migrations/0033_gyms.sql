-- Gym profiles (#291): a gym or home location, the equipment it has, and the one active choice.
-- Additive only: no existing table changes.

CREATE TABLE gyms (
  id TEXT PRIMARY KEY NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  -- JSON array of ExerciseEquipment values, canonical order; [] means nothing saved yet.
  equipment TEXT NOT NULL DEFAULT '[]',
  is_active INTEGER NOT NULL DEFAULT 0 CHECK (is_active IN (0, 1)),
  created_at TEXT NOT NULL,
  UNIQUE (user_id, name)
);

CREATE INDEX gyms_user ON gyms (user_id);

-- At most one active gym per user; the API clears the old one in the same batch.
CREATE UNIQUE INDEX gyms_one_active ON gyms (user_id) WHERE is_active = 1;
