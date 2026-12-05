-- Codes from stammkneipe-billing can add a built-in program to one user's list. An unlisted
-- built-in program shows up only for users holding a grant; everything else stays listed.

ALTER TABLE programs ADD COLUMN listed INTEGER NOT NULL DEFAULT 1;

CREATE TABLE program_grants (
  user_id TEXT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  program_id TEXT NOT NULL REFERENCES programs (id) ON DELETE CASCADE,
  granted_at TEXT NOT NULL,
  PRIMARY KEY (user_id, program_id)
);
