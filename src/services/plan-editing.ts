import type { Locale } from "../domain/locale";
import { isoWeekStart } from "../domain/dates";
import type { ErrorBody, Plan } from "../types";
import {
  cancelStatement,
  invalidMove,
  loadPlanEditRow,
  notPlannedConflict,
  orderConflict,
  readPlan,
  startStatement,
  targetOccupied,
} from "../db/plan-edits";
import { notFound } from "./training";

export type PlanCapabilities = {
  readonly version: 1;
  readonly start: true;
  readonly cancel: true;
  readonly move: true;
  readonly edit_exercises: true;
  readonly series_preview: true;
  readonly series_apply: true;
  readonly revision: "updated_at";
};

/** GET /api/plan-editing: the probe an old Worker answers with 404 (ADR-042). */
export function planCapabilities(): PlanCapabilities {
  return {
    version: 1,
    start: true,
    cancel: true,
    move: true,
    edit_exercises: true,
    series_preview: true,
    series_apply: true,
    revision: "updated_at",
  };
}

export type PlanEditResult =
  | { readonly ok: true; readonly plan: Plan; readonly replay: boolean }
  | { readonly ok: false; readonly status: 404 | 409; readonly body: ErrorBody };

async function afterWrite(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale,
): Promise<PlanEditResult> {
  const plan = await readPlan(db, id, userId, locale);

  return plan === undefined
    ? { ok: false, status: 404, body: notFound("plan") }
    : { ok: true, plan, replay: false };
}

/** POST /api/plans/{id}/start: the cross-device signal that protects a unit from edits. */
export async function startPlan(
  db: Readonly<D1Database>,
  planId: string,
  userId: string,
  nowIso: string,
  locale: Locale,
): Promise<PlanEditResult> {
  const row = await loadPlanEditRow(db, planId, userId);

  if (row === undefined) return { ok: false, status: 404, body: notFound("plan") };
  if (row.status !== "planned")
    return { ok: false, status: 409, body: notPlannedConflict(planId) };

  if (row.started_at === null) await startStatement(db, planId, userId, nowIso).run();

  const result = await afterWrite(db, planId, userId, locale);

  return result.ok
    ? { ...result, replay: row.started_at !== null || result.plan.started_at !== nowIso }
    : result;
}

/** POST /api/plans/{id}/cancel: clears the start lock, idempotent. */
export async function cancelPlan(
  db: Readonly<D1Database>,
  planId: string,
  userId: string,
  nowIso: string,
  locale: Locale,
): Promise<PlanEditResult> {
  const row = await loadPlanEditRow(db, planId, userId);

  if (row === undefined) return { ok: false, status: 404, body: notFound("plan") };

  if (row.started_at !== null) await cancelStatement(db, planId, userId, nowIso).run();

  const result = await afterWrite(db, planId, userId, locale);

  return result.ok ? { ...result, replay: row.started_at === null } : result;
}

/** The plan of the same series already on the target day, if any. Independent units may share a day. */
async function seriesOccupant(
  db: Readonly<D1Database>,
  plan: Readonly<Plan>,
  targetOn: string,
): Promise<string | undefined> {
  const raw = await db
    .prepare(
      "SELECT p.id FROM plans p WHERE p.user_id = (SELECT user_id FROM plans WHERE id = ?1)" +
        " AND p.id <> ?1 AND p.planned_on = ?2 AND p.status = 'planned' AND (" +
        " (p.program_run_id IS NOT NULL AND p.program_run_id = (SELECT program_run_id FROM plans WHERE id = ?1))" +
        " OR EXISTS (SELECT 1 FROM routine_runs a JOIN routine_runs b ON a.template_id = b.template_id" +
        " WHERE a.plan_id = ?1 AND b.plan_id = p.id)) LIMIT 1",
    )
    .bind(plan.id, targetOn)
    .first();

  return raw === null ? undefined : String(raw["id"]);
}

/** The nearest open plan of the run before and after this one, as dates. */
async function runNeighbours(
  db: Readonly<D1Database>,
  runId: string,
  plan: Readonly<{ id: string; planned_on: string }>,
): Promise<{ readonly previous: string | null; readonly next: string | null }> {
  const [before, after] = await Promise.all([
    db
      .prepare(
        "SELECT MAX(planned_on) AS planned_on FROM plans WHERE program_run_id = ?1" +
          " AND status = 'planned' AND id <> ?2 AND planned_on < ?3",
      )
      .bind(runId, plan.id, plan.planned_on)
      .first(),
    db
      .prepare(
        "SELECT MIN(planned_on) AS planned_on FROM plans WHERE program_run_id = ?1" +
          " AND status = 'planned' AND id <> ?2 AND planned_on > ?3",
      )
      .bind(runId, plan.id, plan.planned_on)
      .first(),
  ]);

  const previous = before?.["planned_on"];
  const next = after?.["planned_on"];

  return {
    previous: typeof previous === "string" ? previous : null,
    next: typeof next === "string" ? next : null,
  };
}

/**
 * Refusals of a one-off move: today or later, inside the same ISO week, no unit of the same
 * series on the target day, and a program unit stays between its neighbours so A/B order holds.
 */
export async function moveRefusal(
  db: Readonly<D1Database>,
  plan: Readonly<Plan>,
  targetOn: string,
  today: string,
): Promise<ErrorBody | undefined> {
  if (targetOn === plan.planned_on) return undefined;
  if (targetOn < today) return invalidMove("The new day is in the past.");
  if (isoWeekStart(targetOn) !== isoWeekStart(plan.planned_on))
    return invalidMove("Move stays inside the plan's week.");

  if ((await seriesOccupant(db, plan, targetOn)) !== undefined)
    return targetOccupied(plan.id, targetOn);

  if (plan.origin.kind === "program") {
    const { previous, next } = await runNeighbours(db, plan.origin.program_run_id, plan);

    if ((previous !== null && targetOn < previous) || (next !== null && targetOn > next))
      return orderConflict(plan.id);
  }

  return undefined;
}

/** The HTTP status that belongs to an error body, for a handler that already built the body. */
export function bodyStatus(body: Readonly<ErrorBody>): 400 | 404 | 409 {
  if (body.error.code === "not_found") return 404;
  if (body.error.code === "conflict") return 409;

  return 400;
}
