import type { z } from "zod";
import type { NewPlan, NewPlanSet } from "../db/plans";
import type { Checked } from "../domain/set-kind";
import { checkEntries, targetSet } from "../domain/set-kind";
import { validationError } from "../http";
import type { planCreateSchema } from "../plan-schemas";
import type { SetKind, ErrorBody } from "../types";
import { entryKinds } from "./training";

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

/** Refuses unknown and bike exercises, then checks every target set against its exercise kind. */
export async function preparePlan(
  db: Readonly<D1Database>,
  body: Readonly<PlanCreate>,
  userId: string,
): Promise<PreparedPlan> {
  const kinds = await entryKinds(db, body.exercises, userId);

  if (!kinds.ok) return { ok: false, ...kinds.refusal };

  const checked = checkEntries(kinds.entries, planSet);

  if (!checked.ok)
    return { ok: false, status: 400, body: validationError("Invalid plan.", [checked.issue]) };

  return {
    ok: true,
    plan: {
      id: crypto.randomUUID(),
      userId,
      clientRequestId: body.client_request_id ?? null,
      plannedOn: body.planned_on,
      title: body.title,
      notes: body.notes ?? null,
      exercises: checked.value,
      nowIso: new Date().toISOString(),
    },
  };
}
