-- Strava export (S2): one connection per user, one-time OAuth transactions, and one export
-- record per session. Tokens are stored only encrypted (AES-GCM); the plaintext never reaches D1.
CREATE TABLE strava_connections (
  user_id TEXT PRIMARY KEY NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  athlete_id INTEGER NOT NULL,
  scope TEXT NOT NULL,
  access_token TEXT NOT NULL,
  refresh_token TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  connected_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE strava_oauth_transactions (
  state_hash TEXT PRIMARY KEY NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client TEXT NOT NULL CHECK (client IN ('web', 'ios', 'android')),
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  consumed_at TEXT
);
CREATE INDEX strava_oauth_transactions_owner ON strava_oauth_transactions(user_id, created_at);

-- One row per owner and session is the local idempotency key: no second POST after an unclear
-- result, no duplicate after a reconnect. status pending reserves the send before the POST.
CREATE TABLE strava_exports (
  id TEXT PRIMARY KEY NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  session_id TEXT NOT NULL REFERENCES sessions_data(id) ON DELETE CASCADE,
  sport_type TEXT NOT NULL,
  visibility TEXT NOT NULL CHECK (visibility IN ('account_default', 'followers_only', 'only_me')),
  status TEXT NOT NULL CHECK (status IN ('pending', 'sent', 'unknown', 'failed')),
  strava_activity_id TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, session_id)
);
CREATE INDEX strava_exports_owner ON strava_exports(user_id, created_at);
