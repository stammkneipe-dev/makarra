-- Private endurance drafts (triathlon T2): the user's own recipe.
-- user_id is author and owner; discipline and recipe_version are derived from recipe on write.
CREATE TABLE endurance_plans (
  id TEXT PRIMARY KEY NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  planned_on TEXT NOT NULL,
  title TEXT NOT NULL,
  notes TEXT,
  discipline TEXT NOT NULL,
  recipe_version INTEGER NOT NULL,
  recipe TEXT NOT NULL CHECK (json_valid(recipe)),
  revision INTEGER NOT NULL DEFAULT 1,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, client_request_id)
);
CREATE INDEX endurance_plans_owner_day ON endurance_plans(user_id, planned_on);
