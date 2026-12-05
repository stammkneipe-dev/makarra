-- The new built-in programs carry English brand names in every language (Henry, 05.12.2026).
-- 0023 translated four of them into Spanish; restore the shared name. Descriptions stay translated.
UPDATE program_translations SET title = 'Barbell Foundations' WHERE program_id = 'barbell-foundations-3' AND locale = 'es';
UPDATE program_translations SET title = 'Three Tiers' WHERE program_id = 'three-tiers-4' AND locale = 'es';
UPDATE program_translations SET title = 'Power & Pump' WHERE program_id = 'power-and-pump-4' AND locale = 'es';
UPDATE program_translations SET title = 'Golden Era Split' WHERE program_id = 'golden-era-split-6' AND locale = 'es';
