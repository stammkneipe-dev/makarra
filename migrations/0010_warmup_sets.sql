-- Warm-up sets (ADR-009). A warm-up is a strength set no statistic counts.
-- Cardio sets keep 0; the kind rule lives at the API boundary, like ADR-005.
ALTER TABLE sets ADD COLUMN warmup INTEGER NOT NULL DEFAULT 0 CHECK (warmup IN (0, 1));
ALTER TABLE plan_sets ADD COLUMN warmup INTEGER NOT NULL DEFAULT 0 CHECK (warmup IN (0, 1));
ALTER TABLE template_sets ADD COLUMN warmup INTEGER NOT NULL DEFAULT 0 CHECK (warmup IN (0, 1));
