CREATE TABLE trainer_templates (
  id TEXT PRIMARY KEY NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  definition TEXT NOT NULL CHECK (json_valid(definition)),
  updated_at TEXT NOT NULL
);
CREATE INDEX trainer_templates_owner ON trainer_templates(user_id, updated_at DESC);

CREATE TABLE trainer_template_links (
  id TEXT PRIMARY KEY NOT NULL,
  template_id TEXT NOT NULL REFERENCES trainer_templates(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL UNIQUE,
  snapshot TEXT NOT NULL CHECK (json_valid(snapshot)),
  expires_at TEXT NOT NULL
);
CREATE INDEX trainer_links_template ON trainer_template_links(template_id, expires_at);

CREATE INDEX trainer_links_expiry ON trainer_template_links(expires_at);

ALTER TABLE program_exercises ADD COLUMN suggested_weight_kg REAL
  CHECK (suggested_weight_kg BETWEEN 0 AND 500);
