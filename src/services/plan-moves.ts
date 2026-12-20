import { z } from "zod";
import { isoWeekStart } from "../domain/dates";
import type { ErrorBody, PlanOrigin } from "../types";
import { invalidMove, orderConflict, targetOccupied } from "../db/plan-edits";

/** The plan of the same series already on the target day, if any. Independent units may share a day. */
async function seriesOccupant(
  db: Readonly<D1Database>,
  plan: MovablePlan,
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

const neighbourRowSchema = z.object({ planned_on: z.string().nullable() });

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

  return {
    previous: before === null ? null : neighbourRowSchema.parse(before).planned_on,
    next: after === null ? null : neighbourRowSchema.parse(after).planned_on,
  };
}

/**
 * Refusals of a one-off move: today or later, inside the same ISO week, no unit of the same
 * series on the target day, and a program unit stays between its neighbours so A/B order holds.
 */
export async function moveRefusal(
  db: Readonly<D1Database>,
  plan: MovablePlan,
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
type MovablePlan = {
  readonly id: string;
  readonly planned_on: string;
  readonly origin: PlanOrigin;
};

export function bodyStatus(body: Readonly<ErrorBody>): 400 | 404 | 409 {
  if (body.error.code === "not_found") return 404;

  if (body.error.code === "conflict") return 409;

  return 400;
}
