import type { Locale } from "../domain/locale";
import type { ErrorBody, Plan } from "../types";
import {
  cancelStatement,
  loadPlanEditRow,
  notPlannedConflict,
  readPlan,
  startedConflict,
  staleConflict,
  startStatement,
} from "../db/plan-edits";
import { notFound, type Clock } from "./training";
import { deletePlan, findPlan } from "../db/plans";
import { afterProgramPlan } from "./program-runs";

export type PlanCapabilities = {
  readonly version: 1;
  readonly start: true;
  readonly cancel: true;
  readonly move: true;
  readonly edit_exercises: true;
  readonly series_preview: true;
  readonly series_apply: true;
  readonly week_scope: true;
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
    week_scope: true,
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

  if (row.status !== "planned") return { ok: false, status: 409, body: notPlannedConflict(planId) };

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
  expectedStartedAt?: string | null,
): Promise<PlanEditResult> {
  const row = await loadPlanEditRow(db, planId, userId);

  if (row === undefined) return { ok: false, status: 404, body: notFound("plan") };

  // Already clear: idempotent, whatever the queued body says.
  if (row.started_at === null) {
    const result = await afterWrite(db, planId, userId, locale);

    return result.ok ? { ...result, replay: true } : result;
  }

  if (expectedStartedAt !== undefined && row.started_at !== expectedStartedAt)
    return { ok: false, status: 409, body: staleConflict(planId) };

  const written = await cancelStatement(db, planId, userId, nowIso, expectedStartedAt).run();

  if (written.meta.changes === 0) {
    const current = await loadPlanEditRow(db, planId, userId);

    if (current?.started_at !== null)
      return { ok: false, status: 409, body: staleConflict(planId) };
  }

  const result = await afterWrite(db, planId, userId, locale);

  return result.ok ? { ...result, replay: false } : result;
}

export { patchPlan } from "./plan-patch";

export type { PlanClock, PlanPatchResult } from "./plan-patch";

export type PlanDeleteResult =
  | { readonly ok: true }
  | { readonly ok: false; readonly status: 404 | 409; readonly body: ErrorBody };

/** DELETE /api/plans/{id}: a started unit stays; the program hook runs after the delete. */
export async function deletePlanForUser(
  db: Readonly<D1Database>,
  planId: string,
  userId: string,
  clock: Clock,
  locale: Locale,
): Promise<PlanDeleteResult> {
  const plan = await findPlan(db, planId, userId, locale);

  if (plan === undefined) return { ok: false, status: 404, body: notFound("plan") };

  if (plan.started_at !== null) return { ok: false, status: 409, body: startedConflict(planId) };

  const deleted = await deletePlan(db, planId, userId);

  // The start signal may have landed between the read and the delete.
  if (!deleted) return { ok: false, status: 409, body: startedConflict(planId) };

  await afterProgramPlan(
    db,
    plan,
    { status: "deleted", sessionId: null, swapped: [] },
    userId,
    clock,
    locale,
  );

  return { ok: true };
}
