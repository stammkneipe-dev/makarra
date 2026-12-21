import type { z } from "zod";
import type { NewPlan, NewPlanExercise, NewPlanSet } from "../db/plans";
import type { Checked } from "../domain/set-kind";
import { checkEntries, targetSet } from "../domain/set-kind";
import { validationError } from "../http";
import type { planCreateSchema } from "../plan-schemas";
import type { SetKind, ErrorBody } from "../types";
import { entryKinds, keepForLimitations, limitationsFor } from "./training";

type PlanCreate = z.infer<typeof planCreateSchema>;

type PlanSetBody = PlanCreate["exercises"][number]["sets"][number];

export type PreparedPlan =
  | { readonly ok: true; readonly plan: NewPlan }
  | { readonly ok: false; readonly status: 400 | 404 | 409; readonly body: ErrorBody };

function planSet(kind: SetKind, input: PlanSetBody, warmup: boolean): Checked<NewPlanSet> {
  const target = targetSet(kind, input, warmup);

  return target.ok
    ? { ok: true, value: { ...target.value, rest_seconds: input.rest_seconds } }
    : target;
}

export type PreparedExercises =
  | { readonly ok: true; readonly exercises: NewPlanExercise[] }
  | { readonly ok: false; readonly status: 400 | 404 | 409; readonly body: ErrorBody };

/** Refuses unknown and bike exercises, then checks every target set against its exercise kind. */
export async function prepareExercises(
  db: Readonly<D1Database>,
  exercises: Readonly<PlanCreate["exercises"]>,
  userId: string,
): Promise<PreparedExercises> {
  const kinds = await entryKinds(db, exercises, userId);

  if (!kinds.ok) return { ok: false, ...kinds.refusal };

  const checked = checkEntries(kinds.entries, planSet);

  if (!checked.ok)
    return { ok: false, status: 400, body: validationError("Invalid plan.", [checked.issue]) };

  return { ok: true, exercises: checked.value };
}

/**
 * A new plan never contains an exercise that heavily loads a marked joint (issue #438). The
 * limitation profile is the user's own unless a coach acts for an athlete: then the caller
 * passes the athlete's id, because exercise lookup uses an empty id for catalog-only access.
 * Existing plans are untouched: this runs on creation only.
 */
export async function preparePlan(
  db: Readonly<D1Database>,
  body: Readonly<PlanCreate>,
  userId: string,
  limitationUserId: string = userId,
): Promise<PreparedPlan> {
  const prepared = await prepareExercises(db, body.exercises, userId);

  if (!prepared.ok) return prepared;

  const exercises = keepForLimitations(
    prepared.exercises,
    await limitationsFor(db, limitationUserId),
  );

  if (exercises.length === 0)
    return {
      ok: false,
      status: 400,
      body: validationError("Every exercise loads a limited joint.", [
        {
          path: "exercises",
          message: "Drop the exercises that load a marked joint or unmark it in the profile.",
        },
      ]),
    };

  return {
    ok: true,
    plan: {
      id: crypto.randomUUID(),
      userId,
      clientRequestId: body.client_request_id ?? null,
      plannedOn: body.planned_on,
      title: body.title,
      notes: body.notes ?? null,
      exercises,
      nowIso: new Date().toISOString(),
    },
  };
}
