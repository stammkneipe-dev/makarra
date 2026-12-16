-- Widen exercise_translations.locale beyond 'es' for the app's other catalog languages (ADR-019):
-- Portuguese (pt), Ukrainian (uk) and Arabic (ar). SQLite cannot alter a CHECK, so the table is
-- rebuilt and its existing Spanish rows copied. Catalog rows are never deleted by this migration.
CREATE TABLE exercise_translations_new (
  exercise_id TEXT NOT NULL REFERENCES exercises(id) ON DELETE CASCADE,
  locale TEXT NOT NULL CHECK (locale IN ('es', 'pt', 'uk', 'ar')),
  name TEXT NOT NULL CHECK (length(trim(name)) > 0),
  instructions TEXT NOT NULL DEFAULT '[]' CHECK (json_valid(instructions) AND json_type(instructions) = 'array'),
  PRIMARY KEY (exercise_id, locale)
) WITHOUT ROWID;

INSERT INTO exercise_translations_new (exercise_id, locale, name, instructions)
SELECT exercise_id, locale, name, instructions FROM exercise_translations;

DROP TABLE exercise_translations;

ALTER TABLE exercise_translations_new RENAME TO exercise_translations;
