CREATE TABLE users (
  id TEXT PRIMARY KEY,
  email TEXT NOT NULL,
  created_at TEXT NOT NULL
);

CREATE TABLE auth_identities (
  issuer TEXT NOT NULL,
  subject TEXT NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  email TEXT,
  linked_at TEXT NOT NULL,
  PRIMARY KEY (issuer, subject)
);

CREATE TABLE profiles (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  display_name TEXT NOT NULL,
  height_cm INTEGER,
  weekly_strength_target INTEGER NOT NULL DEFAULT 3,
  updated_at TEXT NOT NULL
);

CREATE TABLE login_transactions (
  state TEXT PRIMARY KEY,
  provider_id TEXT NOT NULL,
  nonce TEXT NOT NULL,
  code_verifier TEXT NOT NULL,
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  consumed_at TEXT
);

CREATE TABLE sessions (
  token_hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  last_seen_at TEXT
);

CREATE TABLE api_tokens (
  token_hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  created_at TEXT NOT NULL,
  last_used_at TEXT,
  revoked_at TEXT
);

CREATE TABLE exercises (
  id TEXT PRIMARY KEY,
  user_id TEXT REFERENCES users(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  muscle_group TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('strength', 'bike')),
  video_url TEXT,
  created_at TEXT NOT NULL
);
CREATE INDEX idx_exercises_user ON exercises (user_id);

CREATE TABLE sessions_data (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  performed_on TEXT NOT NULL,
  type TEXT NOT NULL CHECK (type IN ('strength', 'bike')),
  notes TEXT,
  duration_min INTEGER,
  distance_km REAL,
  kcal INTEGER,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  CHECK (
    (type = 'strength' AND duration_min IS NULL AND distance_km IS NULL AND kcal IS NULL)
    OR (type = 'bike' AND duration_min IS NOT NULL)
  ),
  UNIQUE (user_id, client_request_id)
);
CREATE INDEX idx_training_user_date ON sessions_data (user_id, performed_on);

CREATE TABLE session_exercises (
  id TEXT PRIMARY KEY,
  session_id TEXT NOT NULL REFERENCES sessions_data(id) ON DELETE CASCADE,
  exercise_id TEXT NOT NULL REFERENCES exercises(id),
  position INTEGER NOT NULL,
  notes TEXT,
  UNIQUE (session_id, position)
);

CREATE TABLE sets (
  id TEXT PRIMARY KEY,
  session_exercise_id TEXT NOT NULL REFERENCES session_exercises(id) ON DELETE CASCADE,
  set_number INTEGER NOT NULL,
  reps INTEGER NOT NULL,
  weight_kg REAL NOT NULL,
  UNIQUE (session_exercise_id, set_number)
);

CREATE TABLE bodyweight (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_on TEXT NOT NULL,
  weight_kg REAL NOT NULL,
  notes TEXT,
  created_at TEXT NOT NULL,
  UNIQUE (user_id, measured_on)
);
CREATE INDEX idx_bodyweight_user_date ON bodyweight (user_id, measured_on);
