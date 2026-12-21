import type { Locale } from "../domain/locale";
import type { PlanPatch } from "../plan-schemas";
import type { ErrorBody, Plan, PlanOrigin } from "../types";
import type { NewPlanExercise } from "../db/plans";
import { movePlan, replacePlanExercises } from "../db/plan-edit";
import { staleConflict, startedConflict } from "../db/plan-edits";
import { findPlan, updatePlan } from "../db/plans";
import { prepareExercises } from "./plans";
import { afterProgramPlan } from "./program-runs";
import { notFound, refusedSession } from "./training";
import { bodyStatus, moveRefusal } from "./plan-moves";

type PatchPlanView = {
  readonly id: string;
  readonly planned_on: string;
  readonly title: string;
  readonly notes: string | null;
  readonly status: "planned" | "done" | "skipped";
  readonly session_id: string | null;
  readonly updated_at: string;
  readonly started_at: string | null;
  readonly program_run_id: string | null;
  readonly origin: PlanOrigin;
};

export type PlanClock = {
  readonly now: number;
  readonly today: string;
  readonly locale: Locale;
};

export type PlanPatchResult =
  | { readonly ok: true; readonly plan: Plan }
  | { readonly ok: false; readonly status: 400 | 404 | 409; readonly body: ErrorBody };

type Refusal = { readonly status: 400 | 404 | 409; readonly body: ErrorBody };

type PlanStatus = "planned" | "done" | "skipped";

/** The stored fields a PATCH writes: omitted keys keep the plan's value, session_id is resolved. */
function patchFields(
  plan: Readonly<{ planned_on: string; title: string; notes: string | null; status: PlanStatus }>,
  patch: Readonly<{
    planned_on?: string | undefined;
    title?: string | undefined;
    notes?: string | null | undefined;
    status?: PlanStatus | undefined;
  }>,
  sessionId: string | null,
) {
  return {
    planned_on: patch.planned_on ?? plan.planned_on,
    title: patch.title ?? plan.title,
    notes: patch.notes === undefined ? plan.notes : patch.notes,
    status: patch.status ?? plan.status,
    session_id: sessionId,
  };
}

/** Revision, start lock, and status: the refusals that need no other row. */
function basicRefusal(plan: PatchPlanView, patch: Readonly<PlanPatch>): Refusal | undefined {
  const expected = patch.expected_updated_at ?? null;

  if (expected !== null && expected !== plan.updated_at)
    return { status: 409, body: staleConflict(plan.id) };

  const touches = patch.planned_on !== undefined || patch.exercises !== undefined;

  if (touches && plan.started_at !== null) return { status: 409, body: startedConflict(plan.id) };

  if (patch.exercises !== undefined && plan.status !== "planned")
    return {
      status: 409,
      body: {
        error: {
          code: "conflict",
          message: "Only a planned unit can be changed this way.",
          details: { id: plan.id, reason: "not_planned" },
        },
      },
    };

  return undefined;
}

/** The move rules and the session link, which need a query. */
async function linkedRefusal(
  db: Readonly<D1Database>,
  plan: PatchPlanView,
  patch: Readonly<PlanPatch>,
  clock: Readonly<PlanClock>,
  userId: string,
): Promise<Refusal | undefined> {
  const targetOn = patch.planned_on ?? plan.planned_on;

  if (targetOn !== plan.planned_on) {
    const refused = await moveRefusal(db, plan, targetOn, clock.today);

    if (refused !== undefined) return { status: bodyStatus(refused), body: refused };
  }

  const sessionId = patch.session_id === undefined ? plan.session_id : patch.session_id;
  const refused = await refusedSession(db, sessionId, plan.session_id, userId, clock.locale);

  return refused === undefined ? undefined : { status: 400, body: refused };
}

async function preparedExercises(
  db: Readonly<D1Database>,
  patch: Readonly<PlanPatch>,
  visibilityUserId: string,
): Promise<
  | { readonly ok: true; readonly exercises: readonly NewPlanExercise[] | undefined }
  | { readonly ok: false; readonly status: 400 | 404 | 409; readonly body: ErrorBody }
> {
  if (patch.exercises === undefined) return { ok: true, exercises: undefined };

  const prepared = await prepareExercises(db, patch.exercises, visibilityUserId);

  return prepared.ok
    ? { ok: true, exercises: prepared.exercises }
    : { ok: false, status: prepared.status, body: prepared.body };
}

function writePatch(
  db: Readonly<D1Database>,
  plan: PatchPlanView,
  patch: Readonly<PlanPatch>,
  exercises: readonly NewPlanExercise[] | undefined,
  sessionId: string | null,
  clock: Readonly<PlanClock>,
  userId: string,
): Promise<boolean> {
  const expected = patch.expected_updated_at ?? null;
  const fields = patchFields(plan, patch, sessionId);
  const nowIso = new Date(clock.now).toISOString();

  if (exercises !== undefined)
    return replacePlanExercises(db, plan.id, userId, fields, exercises, nowIso, expected);

  if (patch.planned_on !== undefined && patch.planned_on !== plan.planned_on)
    return movePlan(db, plan.id, userId, fields, nowIso, expected);

  return updatePlan(db, plan.id, userId, fields, nowIso, { expectedRevision: expected });
}

/** Whose exercises a patch may name. The default is the plan owner's whole visible catalog. */
export type PlanPatchOptions = {
  /** "" allows only the public catalog, for a trainer editing an athlete's plan. */
  readonly exerciseVisibilityUserId?: string;
};

/**
 * The PATCH of one plan, shared by REST and Coach: revision check, started protection, one-off
 * move rules, exercise replacement, session link, and the program hook. Owner-scoped.
 */
export async function patchPlan(
  db: Readonly<D1Database>,
  planId: string,
  userId: string,
  patch: Readonly<PlanPatch>,
  clock: Readonly<PlanClock>,
  options: Readonly<PlanPatchOptions> = {},
): Promise<PlanPatchResult> {
  const plan = await findPlan(db, planId, userId, clock.locale);

  if (plan === undefined) return { ok: false, status: 404, body: notFound("plan") };

  const basic = basicRefusal(plan, patch);
  const linked = basic ?? (await linkedRefusal(db, plan, patch, clock, userId));

  if (linked !== undefined) return { ok: false, ...linked };

  const prepared = await preparedExercises(db, patch, options.exerciseVisibilityUserId ?? userId);

  if (!prepared.ok) return { ok: false, status: prepared.status, body: prepared.body };

  const sessionId = patch.session_id === undefined ? plan.session_id : patch.session_id;
  const written = await writePatch(db, plan, patch, prepared.exercises, sessionId, clock, userId);

  if (!written) {
    const current = await findPlan(db, plan.id, userId, clock.locale);

    return {
      ok: false,
      status: 409,
      body:
        (current?.started_at ?? null) === null ? staleConflict(plan.id) : startedConflict(plan.id),
    };
  }

  await afterProgramPlan(
    db,
    plan,
    { status: patch.status ?? plan.status, sessionId, swapped: patch.swapped_exercise_ids ?? [] },
    userId,
    () => clock.now,
    clock.locale,
  );

  const updated = await findPlan(db, plan.id, userId, clock.locale);

  return updated === undefined
    ? { ok: false, status: 404, body: notFound("plan") }
    : { ok: true, plan: updated };
}
