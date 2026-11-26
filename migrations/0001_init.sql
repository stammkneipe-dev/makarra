CREATE TABLE exercises (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  muscle_group TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('strength', 'bike')),
  created_at TEXT NOT NULL
);

CREATE TABLE sessions (
  id TEXT PRIMARY KEY,
  client_request_id TEXT UNIQUE,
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
  )
);

CREATE TABLE session_exercises (
  id TEXT PRIMARY KEY,
  session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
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
  measured_on TEXT NOT NULL UNIQUE,
  weight_kg REAL NOT NULL,
  notes TEXT,
  created_at TEXT NOT NULL
);

CREATE INDEX idx_sessions_performed_on ON sessions (performed_on);
CREATE INDEX idx_session_exercises_exercise ON session_exercises (exercise_id);
CREATE INDEX idx_sets_entry ON sets (session_exercise_id);

INSERT INTO exercises (id, name, muscle_group, kind, created_at) VALUES
  ('bankdruecken', 'Bankdrücken', 'chest', 'strength', '2026-11-26T00:00:00.000Z'),
  ('schraegbankdruecken', 'Schrägbankdrücken', 'chest', 'strength', '2026-11-26T00:00:00.000Z'),
  ('butterfly', 'Butterfly', 'chest', 'strength', '2026-11-26T00:00:00.000Z'),
  ('liegestuetz', 'Liegestütz', 'chest', 'strength', '2026-11-26T00:00:00.000Z'),
  ('klimmzuege', 'Klimmzüge', 'back', 'strength', '2026-11-26T00:00:00.000Z'),
  ('latzug', 'Latzug', 'back', 'strength', '2026-11-26T00:00:00.000Z'),
  ('rudern-kurzhantel', 'Kurzhantelrudern', 'back', 'strength', '2026-11-26T00:00:00.000Z'),
  ('rudern-kabel', 'Kabelrudern', 'back', 'strength', '2026-11-26T00:00:00.000Z'),
  ('schulterdruecken', 'Schulterdrücken', 'shoulders', 'strength', '2026-11-26T00:00:00.000Z'),
  ('seitheben', 'Seitheben', 'shoulders', 'strength', '2026-11-26T00:00:00.000Z'),
  ('frontheben', 'Frontheben', 'shoulders', 'strength', '2026-11-26T00:00:00.000Z'),
  ('bizepscurls', 'Bizepscurls', 'arms', 'strength', '2026-11-26T00:00:00.000Z'),
  ('hammercurls', 'Hammercurls', 'arms', 'strength', '2026-11-26T00:00:00.000Z'),
  ('trizepsdruecken', 'Trizepsdrücken', 'arms', 'strength', '2026-11-26T00:00:00.000Z'),
  ('trizeps-ueberkopf', 'Trizeps über Kopf', 'arms', 'strength', '2026-11-26T00:00:00.000Z'),
  ('unterarmstuetz', 'Unterarmstütz', 'core', 'strength', '2026-11-26T00:00:00.000Z'),
  ('crunches', 'Crunches', 'core', 'strength', '2026-11-26T00:00:00.000Z'),
  ('beinheben', 'Beinheben', 'core', 'strength', '2026-11-26T00:00:00.000Z'),
  ('ergometer', 'Indoor-Bike (Zwift)', 'cardio', 'bike', '2026-11-26T00:00:00.000Z');
