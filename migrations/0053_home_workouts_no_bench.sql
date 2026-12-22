-- Replace bench dips in the built-in home definitions with close-grip triceps push-ups.
-- Bench dips need a bench edge under the equipment rules; close-grip push-ups need no gear.
-- Only the reusable definitions change. Existing plans, plan exercises and sessions stay untouched.
UPDATE program_exercises
SET exercise_id = 'push-ups-close-triceps-position'
WHERE id = 'zuhause-ganzkoerper-3:a:4'
  AND workout_id = 'zuhause-ganzkoerper-3:a'
  AND exercise_id = 'bench-dips';

UPDATE ready_workout_exercises
SET exercise_id = 'push-ups-close-triceps-position'
WHERE id IN ('zuhause-oberkoerper-15:3', 'zuhause-ganzkoerper-30:4')
  AND exercise_id = 'bench-dips';

UPDATE programs
SET description = 'Zwei Ganzkörper-Trainings im Wechsel, dreimal pro Woche, nur mit Körpergewicht. Schwerere Varianten und mehr Sätze für alle, die zuhause weiterkommen wollen. Alle Übungen kommen ohne Geräte aus.'
WHERE id = 'zuhause-ganzkoerper-3' AND user_id IS NULL;

UPDATE program_translations
SET description = 'Two full-body workouts in rotation, three times a week, bodyweight only. Harder variations and more sets for getting further at home. Every exercise works without equipment.'
WHERE program_id = 'zuhause-ganzkoerper-3' AND locale = 'en';

UPDATE program_translations
SET description = 'Dos entrenamientos de cuerpo completo que se alternan, tres veces por semana, solo con el peso corporal. Variantes más duras y más series para avanzar en casa. Todos los ejercicios se hacen sin material.'
WHERE program_id = 'zuhause-ganzkoerper-3' AND locale = 'es';

UPDATE ready_workouts
SET description = 'Brust, Schultern und Arme mit Liegestütz-Varianten. Ganz ohne Geräte.'
WHERE id = 'zuhause-oberkoerper-15';

UPDATE ready_workout_translations
SET description = 'Chest, shoulders and arms with push-up variations, no equipment needed.'
WHERE workout_id = 'zuhause-oberkoerper-15' AND locale = 'en';

UPDATE ready_workout_translations
SET description = 'Pecho, hombros y brazos con variantes de flexiones. Sin material.'
WHERE workout_id = 'zuhause-oberkoerper-15' AND locale = 'es';
