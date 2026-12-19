-- Detailed gym equipment, available weights and exercise rules (ADR-038). Additive: old apps keep
-- reading and writing the coarse equipment column; the Worker keeps both in step.
--
-- equipment_detail: JSON array of equipment ids (src/domain/equipment.ts), canonical order.
-- weights: JSON array of {equipment, exercise_id, ranges: [{min_kg, max_kg, step_kg}]}.
-- exercise_allow / exercise_deny: JSON arrays of exercise ids, disjoint.
ALTER TABLE gyms ADD COLUMN equipment_detail TEXT NOT NULL DEFAULT '[]';
ALTER TABLE gyms ADD COLUMN weights TEXT NOT NULL DEFAULT '[]';
ALTER TABLE gyms ADD COLUMN exercise_allow TEXT NOT NULL DEFAULT '[]';
ALTER TABLE gyms ADD COLUMN exercise_deny TEXT NOT NULL DEFAULT '[]';

-- Each coarse value becomes the fine set expandCoarse() gives it; position is the canonical order.
-- A plain table, dropped below: D1 runs a migration as one batch. bodyweight expands to nothing. A gym with an unreadable equipment column stays [].
CREATE TABLE coarse_expansion (coarse TEXT NOT NULL, id TEXT NOT NULL, position INTEGER NOT NULL);

INSERT INTO coarse_expansion (coarse, id, position) VALUES
    ('barbell', 'barbell', 2),
    ('barbell', 'ez_bar', 3),
    ('barbell', 'adjustable_bench', 6),
    ('barbell', 'flat_bench', 7),
    ('barbell', 'bench_press_rack', 9),
    ('barbell', 'squat_rack', 12),
    ('dumbbell', 'dumbbells', 0),
    ('dumbbell', 'adjustable_bench', 6),
    ('dumbbell', 'flat_bench', 7),
    ('kettlebell', 'kettlebells', 1),
    ('cable', 'lat_pulldown', 18),
    ('cable', 'cable', 19),
    ('cable', 'cable_crossover', 20),
    ('cable', 'cable_row', 21),
    ('machine', 'butterfly', 22),
    ('machine', 'reverse_butterfly', 23),
    ('machine', 'leg_extension', 24),
    ('machine', 'leg_curl', 25),
    ('machine', 'leg_press', 26),
    ('machine', 'chest_press', 27),
    ('machine', 'smith_machine', 28),
    ('machine', 'other_machines', 29),
    ('band', 'bands', 5),
    ('other', 'pull_up_bar', 14),
    ('other', 'dip_bars', 15),
    ('other', 'exercise_ball', 30),
    ('other', 'bosu_ball', 31),
    ('other', 'ab_wheel', 32),
    ('other', 'suspension_trainer', 35);

UPDATE gyms SET equipment_detail = COALESCE((
  SELECT json_group_array(id) FROM (
    SELECT DISTINCT e.id, e.position FROM json_each(gyms.equipment) j
    JOIN coarse_expansion e ON e.coarse = j.value
    ORDER BY e.position
  )
), '[]')
WHERE json_valid(equipment);

DROP TABLE coarse_expansion;
