import type { ExerciseKind, ExerciseMeasure, SetKind, SetType } from "../types";
import { supersetIssue } from "./supersets";

export { supersetIssue } from "./supersets";

/** A set as the API reads it, before the exercise kind decides which fields it needs. */
export type SetInput = Readonly<{
  reps?: number | undefined;
  weight_kg?: number | null | undefined;
  duration_s?: number | null | undefined;
  distance_m?: number | null | undefined;
  level?: number | null | undefined;
  set_type?: SetType | undefined;
  rpe?: number | null | undefined;
  rir?: number | null | undefined;
}>;

export type Interval = {
  readonly duration_s: number | null;
  readonly distance_m: number | null;
  readonly level: number | null;
};

/** A warm-up is a strength set no statistic counts (ADR-009). */
type Role = { readonly warmup: boolean };

/** Set type and effort rating of a logged set (issue #288); defaults keep old apps' payloads valid. */
type Effort = {
  readonly set_type: SetType;
  readonly rpe: number | null;
  readonly rir: number | null;
};

/** A set to store in a session. */
export type LoggedSet = Interval &
  Role &
  Effort & { readonly reps: number; readonly weight_kg: number };

/** A target set to store in a plan; weight_kg null means no weight target. */
export type TargetSet = Interval &
  Role & { readonly reps: number; readonly weight_kg: number | null };

export type SetIssue = { readonly path: string; readonly message: string };

export type Checked<T> =
  | { readonly ok: true; readonly value: T }
  | { readonly ok: false; readonly issue: SetIssue };

export type Kinded<E> = { readonly entry: E; readonly kind: SetKind };

export type SetCheck<I extends SetInput, S> = (
  kind: SetKind,
  input: I,
  warmup: boolean,
) => Checked<S>;

/** The set shape an exercise takes; a bike exercise has none, it is a session of its own. */
export function setKindOf(
  exercise: Readonly<{ kind: ExerciseKind; measure: ExerciseMeasure }>,
): SetKind | undefined {
  if (exercise.kind === "bike") return undefined;

  if (exercise.kind === "cardio") return "cardio";

  return exercise.measure === "time" ? "time" : "strength";
}

const CARDIO_WARMUP = "A cardio set cannot be a warm-up; the cardio exercise is the warm-up.";

const INTERVAL_FIELDS: readonly ("duration_s" | "distance_m" | "level")[] = [
  "duration_s",
  "distance_m",
  "level",
];

function present(value: number | null | undefined): value is number {
  return value !== undefined && value !== null;
}

function refuse<T>(path: string, message: string): Checked<T> {
  return { ok: false, issue: { path, message } };
}

const CARDIO_FIELDS: readonly ("distance_m" | "level")[] = ["distance_m", "level"];

function firstPresent(
  input: SetInput,
  fields: readonly ("duration_s" | "distance_m" | "level")[],
  message: string,
): SetIssue | undefined {
  const field = fields.find((name) => present(input[name]));

  return field === undefined ? undefined : { path: field, message };
}

/**
 * A strength set has no interval fields. A time or cardio set needs duration_s and keeps reps 1;
 * a time set has no distance or level, a cardio set keeps weight_kg 0.
 */
function kindIssue(kind: SetKind, input: SetInput): SetIssue | undefined {
  if (kind === "strength")
    return firstPresent(input, INTERVAL_FIELDS, "Not allowed on a strength exercise.");

  const name = kind === "time" ? "time" : "cardio";

  if (!present(input.duration_s))
    return { path: "duration_s", message: "Required on a " + name + " exercise." };

  if (input.reps !== undefined && input.reps !== 1)
    return { path: "reps", message: "A " + name + " set has reps 1." };

  if (kind === "time") return firstPresent(input, CARDIO_FIELDS, "Not allowed on a time exercise.");

  if (present(input.weight_kg) && input.weight_kg !== 0)
    return { path: "weight_kg", message: "A cardio set has weight_kg 0." };

  return undefined;
}

function cardioInterval(input: SetInput): Interval {
  return {
    duration_s: input.duration_s ?? null,
    distance_m: input.distance_m ?? null,
    level: input.level ?? null,
  };
}

const NO_INTERVAL: Interval = { duration_s: null, distance_m: null, level: null };

/** A time set holds duration_s only; distance and level belong to cardio. */
function held(input: SetInput): Interval {
  return { duration_s: input.duration_s ?? null, distance_m: null, level: null };
}

/** The hold an old app's plank of 1 rep stands for; the built-in programs planned it so (ADR-016). */
export const DEFAULT_HOLD_S = 30;

/**
 * An app from before issue #93 sends a plank as reps; the user meant seconds ("30 WH" was 30 s).
 * Without duration_s, reps above 1 on a time set are the seconds held; 1 rep or none is
 * DEFAULT_HOLD_S, so an old app's starter template with "3 × 1" still saves.
 */
export function heldInput(input: SetInput): SetInput {
  if (present(input.duration_s)) return input;

  const reps = input.reps ?? 1;

  return { ...input, reps: 1, duration_s: reps > 1 ? reps : DEFAULT_HOLD_S };
}

export function loggedSet(kind: SetKind, sent: SetInput, warmup: boolean): Checked<LoggedSet> {
  const input = kind === "time" ? heldInput(sent) : sent;
  const issue = kindIssue(kind, input);

  if (issue !== undefined) return { ok: false, issue };

  const effort: Effort = {
    set_type: input.set_type ?? "normal",
    rpe: input.rpe ?? null,
    rir: input.rir ?? null,
  };

  if (kind === "cardio")
    return warmup
      ? refuse("warmup", CARDIO_WARMUP)
      : { ok: true, value: { reps: 1, weight_kg: 0, warmup, ...effort, ...cardioInterval(input) } };

  // A plank without a plate weighs 0 kg; the weight is optional on a time set.
  if (kind === "time")
    return {
      ok: true,
      value: { reps: 1, weight_kg: input.weight_kg ?? 0, warmup, ...effort, ...held(input) },
    };

  if (input.reps === undefined) return refuse("reps", "Required on a strength exercise.");

  if (!present(input.weight_kg)) return refuse("weight_kg", "Required on a strength exercise.");

  return {
    ok: true,
    value: { reps: input.reps, weight_kg: input.weight_kg, warmup, ...effort, ...NO_INTERVAL },
  };
}

export function targetSet(kind: SetKind, sent: SetInput, warmup: boolean): Checked<TargetSet> {
  const input = kind === "time" ? heldInput(sent) : sent;
  const issue = kindIssue(kind, input);

  if (issue !== undefined) return { ok: false, issue };

  if (kind === "cardio")
    return warmup
      ? refuse("warmup", CARDIO_WARMUP)
      : { ok: true, value: { reps: 1, weight_kg: null, warmup, ...cardioInterval(input) } };

  if (kind === "time")
    return {
      ok: true,
      value: { reps: 1, weight_kg: input.weight_kg ?? null, warmup, ...held(input) },
    };

  if (input.reps === undefined) return refuse("reps", "Required on a strength exercise.");

  return {
    ok: true,
    value: { reps: input.reps, weight_kg: input.weight_kg ?? null, warmup, ...NO_INTERVAL },
  };
}

/** Checks every set against the kind; issue paths read <field>.<n>.<set field>. */
export function checkSets<I extends SetInput, S>(
  kind: SetKind,
  sets: readonly I[],
  check: SetCheck<I, S>,
  warmup = false,
): Checked<S[]> {
  const checked: S[] = [];
  const field = warmup ? "warmup_sets." : "sets.";

  for (const [index, input] of sets.entries()) {
    const result = check(kind, input, warmup);

    if (!result.ok)
      return refuse(field + String(index) + "." + result.issue.path, result.issue.message);

    checked.push(result.value);
  }

  return { ok: true, value: checked };
}

type Roled<I> = Readonly<{
  sets: readonly I[];
  warmup_sets?: readonly I[] | undefined;
  superset?: number | null | undefined;
}>;

export type CheckedEntry<E, S> = Omit<E, "sets" | "warmup_sets"> & {
  readonly warmup_sets: S[];
  readonly sets: S[];
};

/** Warm-ups then work sets of one entry; cardio has no warm-ups (ADR-005, ADR-009). */
export function checkEntry<I extends SetInput, E extends Roled<I>, S>(
  { entry, kind }: Readonly<Kinded<E>>,
  check: SetCheck<I, S>,
): Checked<CheckedEntry<E, S>> {
  const warmups = entry.warmup_sets ?? [];

  if (kind === "cardio" && warmups.length > 0) return refuse("warmup_sets", CARDIO_WARMUP);

  const warmupSets = checkSets(kind, warmups, check, true);

  if (!warmupSets.ok) return warmupSets;

  const sets = checkSets(kind, entry.sets, check);

  if (!sets.ok) return sets;

  return { ok: true, value: { ...entry, warmup_sets: warmupSets.value, sets: sets.value } };
}

/** Checks the sets of every entry, then the supersets; issue paths read exercises.<n>.<field>. */
export function checkEntries<I extends SetInput, E extends Roled<I>, S>(
  entries: readonly Kinded<E>[],
  check: SetCheck<I, S>,
): Checked<CheckedEntry<E, S>[]> {
  const checked: CheckedEntry<E, S>[] = [];

  for (const [index, kinded] of entries.entries()) {
    const result = checkEntry(kinded, check);

    if (!result.ok)
      return refuse("exercises." + String(index) + "." + result.issue.path, result.issue.message);

    checked.push(result.value);
  }

  const grouped = entries.map(({ entry, kind }) => ({ superset: entry.superset ?? null, kind }));
  const issue = supersetIssue(grouped);

  return issue === undefined ? { ok: true, value: checked } : { ok: false, issue };
}
