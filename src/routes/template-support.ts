import type { z } from "zod";
import type { NewPlanSet } from "../db/plans";
import type { NewTemplateExercise } from "../db/templates";
import type { Checked } from "../domain/set-kind";
import { checkEntries, targetSet } from "../domain/set-kind";
import { validationError } from "../http";
import type { planExerciseCreateSchema } from "../plan-schemas";
import type { AttachableKind, ErrorBody } from "../types";
import { entryKinds } from "./training-support";

export { carryOver } from "../domain/template-carry";

type ExerciseBody = z.infer<typeof planExerciseCreateSchema>;

type SetBody = ExerciseBody["sets"][number];

export type PreparedExercises =
  | { readonly ok: true; readonly exercises: readonly NewTemplateExercise[] }
  | { readonly ok: false; readonly status: 400 | 404 | 409; readonly body: ErrorBody };

function templateSet(kind: AttachableKind, input: SetBody, warmup: boolean): Checked<NewPlanSet> {
  const target = targetSet(kind, input, warmup);

  return target.ok
    ? { ok: true, value: { ...target.value, rest_seconds: input.rest_seconds } }
    : target;
}

/**
 * Same rules as plans: unknown is 404, bike is 409, and each target set must fit its exercise
 * kind (strength reps, cardio duration_s) or the body is 400.
 */
export async function prepareTemplateExercises(
  db: Readonly<D1Database>,
  exercises: readonly ExerciseBody[],
  userId: string,
): Promise<PreparedExercises> {
  const kinds = await entryKinds(db, exercises, userId);

  if (!kinds.ok) return { ok: false, ...kinds.refusal };

  const checked = checkEntries(kinds.entries, templateSet);

  if (!checked.ok)
    return { ok: false, status: 400, body: validationError("Invalid template.", [checked.issue]) };

  return { ok: true, exercises: checked.value };
}
