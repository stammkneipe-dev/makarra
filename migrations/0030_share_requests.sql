CREATE TABLE share_requests (
  id TEXT PRIMARY KEY NOT NULL,
  code_hash TEXT NOT NULL UNIQUE,
  viewer_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  resources TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  claimed INTEGER NOT NULL DEFAULT 0 CHECK (claimed IN (0, 1))
);
CREATE INDEX share_requests_pending ON share_requests(viewer_id, claimed, expires_at);
ALTER TABLE plans ADD COLUMN created_by_user_id TEXT REFERENCES users(id) ON DELETE SET NULL;
