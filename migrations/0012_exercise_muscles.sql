-- JSON array of {"muscle": <MUSCLES id>, "role": "primary"|"secondary"} (ADR-011).
-- Custom, cardio and bike exercises start empty; 0013 fills the strength catalog.
ALTER TABLE exercises ADD COLUMN muscles TEXT NOT NULL DEFAULT '[]';
