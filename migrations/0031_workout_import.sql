-- Workout import from other apps (ADR-034). import_batches holds one uploaded CSV between the
-- review step and the commit: scoped to its user, deleted after the commit and expiring after an
-- hour otherwise. imported_workouts is the idempotency guard: its primary key means the same
-- workout from the same source imports once. session_id cascades, so deleting an imported session
-- lets the same file import it again.
CREATE TABLE import_batches (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  source TEXT NOT NULL CHECK (source IN ('hevy', 'strong', 'fitnotes')),
  filename TEXT,
  payload TEXT NOT NULL,
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL
);
CREATE INDEX idx_import_batches_user ON import_batches (user_id, expires_at);

CREATE TABLE imported_workouts (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  source TEXT NOT NULL CHECK (source IN ('hevy', 'strong', 'fitnotes')),
  dedupe_key TEXT NOT NULL,
  session_id TEXT NOT NULL REFERENCES sessions_data(id) ON DELETE CASCADE,
  imported_at TEXT NOT NULL,
  PRIMARY KEY (user_id, source, dedupe_key)
);
CREATE INDEX idx_imported_workouts_session ON imported_workouts (session_id);
