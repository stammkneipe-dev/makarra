-- Catalog names and steps in further languages (issue #52, ADR-019). English stays in
-- exercises.name / instructions and German in name_de / instructions_de, which installed apps read.
-- Every other language is one row per exercise and locale. instructions is a JSON array with one
-- step per English step, or [] while only the name is translated. Rows come from
-- data/exercises.<locale>.json through scripts/seed-exercise-translations.mjs in later migrations.
-- Deleting an own exercise drops its rows; catalog rows are never deleted.
CREATE TABLE exercise_translations (
  exercise_id TEXT NOT NULL REFERENCES exercises(id) ON DELETE CASCADE,
  locale TEXT NOT NULL CHECK (locale IN ('es')),
  name TEXT NOT NULL CHECK (length(trim(name)) > 0),
  instructions TEXT NOT NULL DEFAULT '[]' CHECK (json_valid(instructions) AND json_type(instructions) = 'array'),
  PRIMARY KEY (exercise_id, locale)
) WITHOUT ROWID;
