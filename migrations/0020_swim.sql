-- Swim sessions (issue #99, ADR-017). SQLite cannot change a CHECK in place, so sessions_data is
-- rebuilt with 'swim' as a third type and two new columns, like exercises in 0007. Unlike
-- exercises, sessions_data is referenced with ON DELETE actions: DROP TABLE runs an implicit
-- DELETE, which would cascade into session_exercises and sets and null plans.session_id and
-- program_run_sessions.session_id. D1 does not let a migration turn foreign_keys off. So every id
-- is first moved aside: no reference has an ON UPDATE action, the children keep the old id, and
-- the drop deletes rows nobody points at. defer_foreign_keys holds the dangling references until
-- the commit, when the copy has put every id back. test/api-swim.spec.ts runs foreign_key_check.
PRAGMA defer_foreign_keys = on;

CREATE TABLE sessions_data_backup AS SELECT * FROM sessions_data;

UPDATE sessions_data SET id = 'migrating-0020:' || id;

DROP TABLE sessions_data;

-- distance_m is whole meters; pool_length_m is the lap length, null in open water or unknown.
CREATE TABLE sessions_data (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client_request_id TEXT,
  performed_on TEXT NOT NULL,
  type TEXT NOT NULL CHECK (type IN ('strength', 'bike', 'swim')),
  notes TEXT,
  duration_min INTEGER,
  distance_km REAL,
  kcal INTEGER,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  distance_m INTEGER CHECK (distance_m BETWEEN 0 AND 100000),
  pool_length_m INTEGER CHECK (pool_length_m BETWEEN 10 AND 100),
  CHECK (
    (type = 'strength' AND duration_min IS NULL AND distance_km IS NULL AND kcal IS NULL
      AND distance_m IS NULL AND pool_length_m IS NULL)
    OR (type = 'bike' AND duration_min IS NOT NULL AND distance_m IS NULL
      AND pool_length_m IS NULL)
    OR (type = 'swim' AND duration_min IS NOT NULL AND distance_km IS NULL)
  ),
  UNIQUE (user_id, client_request_id)
);

INSERT INTO sessions_data (id, user_id, client_request_id, performed_on, type, notes,
  duration_min, distance_km, kcal, created_at, updated_at)
SELECT id, user_id, client_request_id, performed_on, type, notes, duration_min, distance_km,
  kcal, created_at, updated_at FROM sessions_data_backup;

DROP TABLE sessions_data_backup;

CREATE INDEX idx_training_user_date ON sessions_data (user_id, performed_on);
