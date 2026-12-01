-- Native app login (ADR-004). The login transaction remembers which client started it; the callback
-- for an app login stores a one-time handoff code (SHA-256 only) instead of setting a cookie, and the
-- app exchanges the code for an api_tokens row with source 'app'. Coach-agent tokens stay 'manual'.
ALTER TABLE login_transactions ADD COLUMN client TEXT NOT NULL DEFAULT 'web' CHECK (client IN ('web', 'ios'));

CREATE TABLE login_handoffs (
  code_hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  consumed_at TEXT
);

ALTER TABLE api_tokens ADD COLUMN source TEXT NOT NULL DEFAULT 'manual' CHECK (source IN ('manual', 'app'));
