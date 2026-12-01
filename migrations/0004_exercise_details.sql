-- German names, how-to steps in English and German, and the number of how-to images per exercise.
-- Images live in the public R2 bucket makarra-images at <id>/<n>.jpg; the API only reports the count.
-- Steps are JSON arrays of strings. Custom exercises start without any of them.
ALTER TABLE exercises ADD COLUMN name_de TEXT;
ALTER TABLE exercises ADD COLUMN instructions TEXT NOT NULL DEFAULT '[]';
ALTER TABLE exercises ADD COLUMN instructions_de TEXT NOT NULL DEFAULT '[]';
ALTER TABLE exercises ADD COLUMN image_count INTEGER NOT NULL DEFAULT 0 CHECK (image_count >= 0);
