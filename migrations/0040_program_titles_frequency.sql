-- Every built-in program title names its weekly frequency, so "Ganzkörper Einsteiger 3×" no longer
-- reads like the 2× plan and Push/Pull/Beine 3× and 6× stay apart. Idempotent: titles that already
-- end with their frequency stay as they are.
UPDATE programs SET title = title || ' ' || sessions_per_week || '×'
WHERE user_id IS NULL AND title NOT LIKE '% ' || sessions_per_week || '×';

UPDATE program_translations SET title = title || ' ' || (
  SELECT p.sessions_per_week FROM programs p WHERE p.id = program_translations.program_id
) || '×'
WHERE program_id IN (SELECT id FROM programs WHERE user_id IS NULL)
  AND title NOT LIKE '% ' || (
    SELECT p.sessions_per_week FROM programs p WHERE p.id = program_translations.program_id
  ) || '×';
