import type { SeriesPreview } from "../domain/plan-series";
import type { SeriesSource } from "./plan-series-reads";

/** The SQL of the batch guard; placeholders start at ?2 (the guard revision is ?1). */
function guardCondition(routine: boolean, weekOnly: boolean): string {
  return (
    "(SELECT updated_at FROM " +
    (routine ? "templates" : "program_runs") +
    " WHERE id = ?2) = ?3" +
    " AND (SELECT count(*) FROM json_each(?4) j JOIN plans p ON p.id = json_extract(j.value, '$.id')" +
    " WHERE p.updated_at = ?5 AND p.planned_on = json_extract(j.value, '$.to_on')" +
    " AND p.started_at IS NULL AND " +
    (weekOnly ? "p.edited_at = ?5" : "p.edited_at IS NULL") +
    ") = ?6" +
    " AND (SELECT count(*) FROM plans WHERE id IN (SELECT value FROM json_each(?7))" +
    " AND updated_at = ?5 AND status = 'skipped' AND started_at IS NULL) = ?8" +
    " AND (SELECT count(*) FROM plans WHERE id IN (SELECT value FROM json_each(?9))" +
    " AND updated_at = ?5 AND status = 'planned' AND started_at IS NULL) = ?10" +
    " AND NOT EXISTS (SELECT 1 FROM plans p WHERE p.user_id = ?11 AND p.status = 'planned'" +
    " AND p.id NOT IN (SELECT value FROM json_each(?12))" +
    " AND p.planned_on IN (SELECT json_extract(value, '$.to_on') FROM json_each(?4))" +
    " AND ((?13 = 'program' AND p.program_run_id = ?2) OR (?13 = 'routine' AND EXISTS (" +
    " SELECT 1 FROM routine_runs a JOIN routine_runs b ON a.template_id = b.template_id" +
    " WHERE a.plan_id = ?14 AND b.plan_id = p.id))))"
  );
}

/** The batch guard: source unchanged (or updated), every touched plan landed, no target collision. */
export function applyGuard(
  source: SeriesSource,
  preview: Readonly<SeriesPreview>,
  expectedSource: string,
  nowIso: string,
  userId: string,
  weekOnly: boolean,
) {
  const moves = preview.entries.filter((entry) => entry.action === "move");
  const skips = preview.entries.filter((entry) => entry.action === "skip");
  const edits = preview.entries.filter((entry) => entry.action === "edit");
  const pairs = JSON.stringify(moves.map((entry) => ({ id: entry.plan_id, to_on: entry.to_on })));
  const excluded = JSON.stringify([...moves, ...skips].map((entry) => entry.plan_id));
  const anchor = preview.entries.find((entry) => entry.action !== "skip")?.plan_id ?? null;

  return {
    condition: guardCondition(source.kind === "routine", weekOnly),
    values: [
      source.id,
      expectedSource,
      pairs,
      nowIso,
      moves.length,
      JSON.stringify(skips.map((entry) => entry.plan_id)),
      skips.length,
      JSON.stringify(edits.map((entry) => entry.plan_id)),
      edits.length,
      userId,
      excluded,
      source.kind,
      anchor,
    ],
  };
}
