-- Talos API keys and Keto shares (#81). Both live outside D1, in Talos and Keto behind the identity
-- gate; these tables only hold what Makarra needs between gate calls.

-- Verified stk_ keys. Only the SHA-256 of a key is stored. A row younger than 10 minutes is trusted
-- without the gate; while the gate is down, a row verified in the last 24 hours still is. A key
-- revoked through Makarra keeps its row with revoked_at set, so it gets a 401 even then.
CREATE TABLE talos_key_cache (
  key_hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  talos_key_id TEXT NOT NULL,
  expires_at TEXT,
  verified_at TEXT NOT NULL,
  revoked_at TEXT
);

CREATE INDEX talos_key_cache_by_key_id ON talos_key_cache (talos_key_id);

-- Invite links to share the training log and/or bodyweight read-only. Only the SHA-256 of the
-- code is stored. Seven days, single use; accepting writes the Keto tuple. Active shares live in
-- Keto alone.
CREATE TABLE share_invitations (
  code_hash TEXT PRIMARY KEY,
  owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  training INTEGER NOT NULL CHECK (training IN (0, 1)),
  bodyweight INTEGER NOT NULL CHECK (bodyweight IN (0, 1)),
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  consumed_at TEXT,
  consumed_by TEXT REFERENCES users(id) ON DELETE SET NULL,
  CHECK (training + bodyweight > 0)
);

CREATE INDEX share_invitations_by_owner ON share_invitations (owner_user_id);
