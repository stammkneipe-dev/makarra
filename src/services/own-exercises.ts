import { exerciseInUse, exerciseNames, insertExercise, updateExercise } from "../db/exercises";
import { exerciseInPlan } from "../db/plan-exercises";
import { exerciseInProgram } from "../db/programs";
import { exerciseInTemplate } from "../db/templates";
import type { MuscleChoice } from "../domain/own-exercise";
import { archivedAt, duplicateOf, nameKey, resolveMuscles } from "../domain/own-exercise";
import type { ExerciseCreate, ExercisePatch } from "../exercise-schemas";
import { validationError } from "../http";
import type { ErrorBody, Exercise, ExerciseKind, ExerciseMeasure } from "../types";

/** Shared by REST and MCP create_exercise, so both refuse the same bodies. */
export type OwnExerciseOutcome =
  | { readonly ok: true; readonly exercise: Exercise }
  | { readonly ok: false; readonly status: 400 | 409; readonly body: ErrorBody };

type Refusal = Extract<OwnExerciseOutcome, { ok: false }>;

const DUPLICATE_MESSAGES = {
  catalog_name: "An exercise with this name is in the catalog.",
  own_name: "You already have an exercise with this name.",
} as const;

function invalid(path: string, message: string): Refusal {
  return {
    ok: false,
    status: 400,
    body: validationError("Invalid exercise.", [{ path, message }]),
  };
}

function conflict(message: string, id: string, reason: string): Refusal {
  return {
    ok: false,
    status: 409,
    body: { error: { code: "conflict", message, details: { id, reason } } },
  };
}

/** A name without letters or digits, or one the catalog or another own exercise already has. */
async function nameRefusal(
  db: Readonly<D1Database>,
  name: string,
  userId: string,
  selfId?: string,
): Promise<Refusal | undefined> {
  if (nameKey(name) === "") return invalid("name", "The name needs a letter or digit.");

  const duplicate = duplicateOf(name, await exerciseNames(db, userId), selfId);

  return duplicate === undefined
    ? undefined
    : conflict(DUPLICATE_MESSAGES[duplicate.reason], duplicate.id, duplicate.reason);
}

function musclesOf(
  kind: ExerciseKind,
  choice: MuscleChoice,
): Pick<Exercise, "muscle_group" | "muscles"> | Refusal {
  const resolved = resolveMuscles(kind, choice);

  if (!resolved.ok) return invalid(resolved.issue.path, resolved.issue.message);

  return { muscle_group: resolved.muscle_group, muscles: resolved.muscles };
}

function emptyAsNull(notes: string | null | undefined): string | null {
  return notes === undefined || notes === null || notes === "" ? null : notes;
}

/** time is a strength measure; cardio and bike count their own way. */
function measureOf(
  kind: ExerciseKind,
  measure: ExerciseMeasure | undefined,
): Pick<Exercise, "measure"> | Refusal {
  if (measure === "time" && kind !== "strength")
    return invalid("measure", "Only strength exercises are measured in time.");

  return { measure: measure ?? "reps" };
}

export async function createOwnExercise(
  db: Readonly<D1Database>,
  input: Readonly<ExerciseCreate>,
  userId: string,
  nowIso: string,
): Promise<OwnExerciseOutcome> {
  const muscles = musclesOf(input.kind, input);

  if ("ok" in muscles) return muscles;

  const measure = measureOf(input.kind, input.measure);

  if ("ok" in measure) return measure;

  const refusal = await nameRefusal(db, input.name, userId);

  if (refusal !== undefined) return refusal;

  const exercise: Exercise = {
    id: input.id ?? crypto.randomUUID(),
    user_id: userId,
    name: input.name,
    kind: input.kind,
    video_url: input.video_url ?? null,
    name_de: null,
    instructions: [],
    instructions_de: [],
    image_count: 0,
    created_at: nowIso,
    ...muscles,
    equipment: input.equipment ?? null,
    notes: emptyAsNull(input.notes),
    archived_at: null,
    ...measure,
  };

  const inserted = await insertExercise(db, exercise);

  if (!inserted) return conflict("Exercise id taken.", exercise.id, "id_taken");

  return { ok: true, exercise };
}

function patchedMuscles(
  exercise: Readonly<Exercise>,
  patch: Readonly<ExercisePatch>,
): Pick<Exercise, "muscle_group" | "muscles"> | Refusal {
  if (patch.muscles === undefined && patch.muscle_group === undefined)
    return { muscle_group: exercise.muscle_group, muscles: exercise.muscles };

  return musclesOf(exercise.kind, patch);
}

/** exercise is the user's own row; catalog rows are refused before this. */
export async function patchOwnExercise(
  db: Readonly<D1Database>,
  exercise: Readonly<Exercise>,
  patch: Readonly<ExercisePatch>,
  userId: string,
  nowIso: string,
): Promise<OwnExerciseOutcome> {
  const muscles = patchedMuscles(exercise, patch);

  if ("ok" in muscles) return muscles;

  const measure = measureOf(exercise.kind, patch.measure ?? exercise.measure);

  if ("ok" in measure) return measure;

  // Logged and planned sets were checked against the old measure; they would read wrong.
  if (measure.measure !== exercise.measure && (await exerciseUsed(db, exercise.id)))
    return conflict("The exercise is used; its measure cannot change.", exercise.id, "in_use");

  if (patch.name !== undefined) {
    const refusal = await nameRefusal(db, patch.name, userId, exercise.id);

    if (refusal !== undefined) return refusal;
  }

  const updated: Exercise = {
    ...exercise,
    ...muscles,
    name: patch.name ?? exercise.name,
    video_url: patch.video_url === undefined ? exercise.video_url : patch.video_url,
    equipment: patch.equipment === undefined ? exercise.equipment : patch.equipment,
    notes: patch.notes === undefined ? exercise.notes : emptyAsNull(patch.notes),
    archived_at: archivedAt(exercise.archived_at, patch.archived, nowIso),
    ...measure,
  };

  await updateExercise(db, updated, userId);

  return { ok: true, exercise: updated };
}

/** In a session, plan, template, program, or program run. */
export async function exerciseUsed(db: Readonly<D1Database>, id: string): Promise<boolean> {
  return (
    (await exerciseInUse(db, id)) ||
    (await exerciseInPlan(db, id)) ||
    (await exerciseInTemplate(db, id)) ||
    (await exerciseInProgram(db, id))
  );
}
