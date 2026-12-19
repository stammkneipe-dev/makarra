CREATE TABLE ai_consent (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  provider TEXT NOT NULL,
  granted INTEGER NOT NULL
);
CREATE TABLE ai_turns (
  user_id TEXT NOT NULL REFERENCES ai_consent(user_id) ON DELETE CASCADE,
  request_id TEXT NOT NULL,
  created INTEGER NOT NULL,
  message TEXT NOT NULL,
  reply TEXT NOT NULL,
  PRIMARY KEY(user_id, request_id)
);
CREATE INDEX ai_history ON ai_turns(user_id, created);
CREATE TABLE ai_actions (
  digest TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES ai_consent(user_id) ON DELETE CASCADE,
  expires INTEGER NOT NULL,
  payload TEXT NOT NULL,
  state TEXT NOT NULL DEFAULT 'pending'
);
CREATE TABLE ai_usage (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  day TEXT NOT NULL,
  created INTEGER NOT NULL,
  request_id TEXT NOT NULL,
  PRIMARY KEY(user_id, request_id)
);
CREATE INDEX ai_daily ON ai_usage(day, user_id);
