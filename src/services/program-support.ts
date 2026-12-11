import type { z } from "zod";
import { findExercise } from "../db/exercises";
import { findTemplate } from "../db/templates";
import { defaultRule, warmupTargets } from "../domain/program-progression";
import type { NewProgramExercise, NewProgramWorkout } from "../domain/programs";
import { normalizeProgram } from "../domain/programs";
import { supersetIssue, targetSet } from "../domain/set-kind";
import { validationError } from "../http";
import type { programExerciseCreateSchema, programWorkoutCreateSchema } from "../program-schemas";
import type { SetKind, ErrorBody, Exercise } from "../types";
import { attachable, notFound, type Locale } from "./training";

type ExerciseBody = z.infer<typeof programExerciseCreateSchema>;

type WorkoutBody = z.infer<typeof programWorkoutCreateSchema>;

export type Refusal = { readonly status: 400 | 404 | 409; readonly body: ErrorBody };

type Checked<T> = { readonly ok: true; readonly value: T } | ({ readonly ok: false } & Refusal);

export type PreparedProgram =
  | { readonly ok: true; readonly workouts: readonly NewProgramWorkout[] }
  | ({ readonly ok: false } & Refusal);

type Known = {
  readonly id: string;
  readonly kind: SetKind;
  readonly muscle_group: string;
};

const DEFAULT_REST_SECONDS = 120;

function invalid<T>(path: string, message: string): Checked<T> {
  return { ok: false, status: 400, body: validationError("Invalid program.", [{ path, message }]) };
}

/** Looks every exercise up once; unknown is 404, bike is 409. */
async function knownExercises(
  db: Readonly<D1Database>,
  ids: readonly string[],
  userId: string,
): Promise<Checked<readonly Known[]>> {
  const unique = [...new Set(ids)];

  const found: (Exercise | undefined)[] = await Promise.all(
    unique.map((id) => findExercise(db, id, userId)),
  );

  const known: Known[] = [];

  for (const [index, id] of unique.entries()) {
    const exercise = found[index];
    const result = attachable(exercise, id);

    if (!result.ok) return { ok: false, ...result.refusal };

    known.push({ id, kind: result.kind, muscle_group: exercise?.muscle_group ?? "" });
  }

  return { ok: true, value: known };
}

const STRENGTH: Known = { id: "", kind: "strength", muscle_group: "" };

function lookup(known: readonly Known[], id: string): Known {
  return known.find((entry) => entry.id === id) ?? STRENGTH;
}

/** A body entry against its exercise kind; a cardio or time entry takes no rule but none. */
function bodyExercise(
  entry: Readonly<ExerciseBody>,
  known: Readonly<Known>,
  path: string,
): Checked<NewProgramExercise> {
  const rule = entry.progression ?? defaultRule(known.kind, known.muscle_group);

  if (known.kind !== "strength" && rule.kind !== "none")
    return invalid(path + ".progression", "A " + known.kind + " exercise has no progression rule.");

  const warmups = entry.warmup_sets ?? [];

  if (known.kind === "cardio" && warmups.length > 0)
    return invalid(path + ".warmup_sets", "A cardio set cannot be a warm-up.");

  const reps = entry.reps ?? (rule.kind === "double" ? rule.rep_min : undefined);
  const target = targetSet(known.kind, { ...entry, reps, weight_kg: null }, false);

  if (!target.ok) return invalid(path + "." + target.issue.path, target.issue.message);

  return {
    ok: true,
    value: {
      exercise_id: entry.exercise_id,
      sets: entry.sets,
      reps: target.value.reps,
      rest_seconds: entry.rest_seconds ?? DEFAULT_REST_SECONDS,
      duration_s: target.value.duration_s,
      distance_m: target.value.distance_m,
      level: target.value.level,
      main: entry.main ?? false,
      progression: rule,
      warmup_sets: warmupTargets(warmups),
      notes: entry.notes ?? null,
      superset: entry.superset ?? null,
    },
  };
}

/**
 * Order, set count, reps, rest, and cardio targets of each first set; weights stay behind and
 * become start weight suggestions at start time.
 */
async function templateWorkout(
  db: Readonly<D1Database>,
  title: string,
  templateId: string,
  userId: string,
  locale: Locale,
): Promise<Checked<NewProgramWorkout>> {
  const template = await findTemplate(db, templateId, userId, locale);

  if (template === undefined) return { ok: false, status: 404, body: notFound("template") };

  const ids: string[] = [];

  for (const exercise of template.exercises) ids.push(exercise.exercise_id);

  const known = await knownExercises(db, ids, userId);

  if (!known.ok) return known;

  const exercises: NewProgramExercise[] = [];

  for (const exercise of template.exercises.slice(0, 20)) {
    const [first] = exercise.sets;
    const kind = lookup(known.value, exercise.exercise_id);

    exercises.push({
      exercise_id: exercise.exercise_id,
      sets: Math.max(1, Math.min(20, exercise.sets.length)),
      reps: first?.reps ?? 1,
      rest_seconds: first?.rest_seconds ?? DEFAULT_REST_SECONDS,
      duration_s: first?.duration_s ?? null,
      distance_m: first?.distance_m ?? null,
      level: first?.level ?? null,
      main: false,
      progression: defaultRule(kind.kind, kind.muscle_group),
      warmup_sets: warmupTargets(exercise.warmup_sets),
      notes: exercise.notes,
      superset: kind.kind === "cardio" ? null : exercise.superset,
    });
  }

  return { ok: true, value: { title, exercises } };
}

async function bodyWorkout(
  db: Readonly<D1Database>,
  workout: Readonly<WorkoutBody>,
  path: string,
  userId: string,
): Promise<Checked<NewProgramWorkout>> {
  const entries = workout.exercises ?? [];
  const ids: string[] = [];

  for (const entry of entries) ids.push(entry.exercise_id);

  const known = await knownExercises(db, ids, userId);

  if (!known.ok) return known;

  const exercises: NewProgramExercise[] = [];

  for (const [index, entry] of entries.entries()) {
    const kind = lookup(known.value, entry.exercise_id);
    const checked = bodyExercise(entry, kind, path + ".exercises." + String(index));

    if (!checked.ok) return checked;

    exercises.push(checked.value);
  }

  const grouped = exercises.map((exercise) => ({
    superset: exercise.superset,
    kind: lookup(known.value, exercise.exercise_id).kind,
  }));

  const issue = supersetIssue(grouped);

  if (issue !== undefined) return invalid(path + "." + issue.path, issue.message);

  return { ok: true, value: { title: workout.title, exercises } };
}

function workoutOf(
  db: Readonly<D1Database>,
  workout: Readonly<WorkoutBody>,
  index: number,
  userId: string,
  locale: Locale,
): Promise<Checked<NewProgramWorkout>> {
  if (workout.template_id !== undefined)
    return templateWorkout(db, workout.title, workout.template_id, userId, locale);

  return bodyWorkout(db, workout, "workouts." + String(index), userId);
}

/** Copies templates, checks every exercise, and aligns repeated exercises to their first entry. */
export async function prepareProgram(
  db: Readonly<D1Database>,
  workouts: readonly WorkoutBody[],
  userId: string,
  locale: Locale,
): Promise<PreparedProgram> {
  const prepared: NewProgramWorkout[] = [];

  for (const [index, workout] of workouts.entries()) {
    // oxlint-disable-next-line no-await-in-loop -- at most 7 workouts; the first refusal wins in order.
    const checked = await workoutOf(db, workout, index, userId, locale);

    if (!checked.ok) return checked;

    prepared.push(checked.value);
  }

  return { ok: true, workouts: normalizeProgram(prepared) };
}
