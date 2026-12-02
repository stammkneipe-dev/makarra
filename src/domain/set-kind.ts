import type { AttachableKind } from "../types";

/** A set as the API reads it, before the exercise kind decides which fields it needs. */
export type SetInput = Readonly<{
  reps?: number | undefined;
  weight_kg?: number | null | undefined;
  duration_s?: number | null | undefined;
  distance_m?: number | null | undefined;
  level?: number | null | undefined;
}>;

export type Interval = {
  readonly duration_s: number | null;
  readonly distance_m: number | null;
  readonly level: number | null;
};

/** A set to store in a session. */
export type LoggedSet = Interval & { readonly reps: number; readonly weight_kg: number };

/** A target set to store in a plan; weight_kg null means no weight target. */
export type TargetSet = Interval & { readonly reps: number; readonly weight_kg: number | null };

export type SetIssue = { readonly path: string; readonly message: string };

export type Checked<T> =
  | { readonly ok: true; readonly value: T }
  | { readonly ok: false; readonly issue: SetIssue };

export type Kinded<E> = { readonly entry: E; readonly kind: AttachableKind };

export type SetCheck<I extends SetInput, S> = (kind: AttachableKind, input: I) => Checked<S>;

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

/** A strength set has no interval fields; a cardio set needs duration_s and keeps reps 1, weight_kg 0. */
function kindIssue(kind: AttachableKind, input: SetInput): SetIssue | undefined {
  if (kind === "strength") {
    const field = INTERVAL_FIELDS.find((name) => present(input[name]));

    return field === undefined
      ? undefined
      : { path: field, message: "Not allowed on a strength exercise." };
  }

  if (!present(input.duration_s))
    return { path: "duration_s", message: "Required on a cardio exercise." };

  if (input.reps !== undefined && input.reps !== 1)
    return { path: "reps", message: "A cardio set has reps 1." };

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

export function loggedSet(kind: AttachableKind, input: SetInput): Checked<LoggedSet> {
  const issue = kindIssue(kind, input);

  if (issue !== undefined) return { ok: false, issue };

  if (kind === "cardio")
    return { ok: true, value: { reps: 1, weight_kg: 0, ...cardioInterval(input) } };

  if (input.reps === undefined) return refuse("reps", "Required on a strength exercise.");

  if (!present(input.weight_kg)) return refuse("weight_kg", "Required on a strength exercise.");

  return { ok: true, value: { reps: input.reps, weight_kg: input.weight_kg, ...NO_INTERVAL } };
}

export function targetSet(kind: AttachableKind, input: SetInput): Checked<TargetSet> {
  const issue = kindIssue(kind, input);

  if (issue !== undefined) return { ok: false, issue };

  if (kind === "cardio")
    return { ok: true, value: { reps: 1, weight_kg: null, ...cardioInterval(input) } };

  if (input.reps === undefined) return refuse("reps", "Required on a strength exercise.");

  return {
    ok: true,
    value: { reps: input.reps, weight_kg: input.weight_kg ?? null, ...NO_INTERVAL },
  };
}

/** Checks every set against the kind; issue paths read sets.<n>.<field>. */
export function checkSets<I extends SetInput, S>(
  kind: AttachableKind,
  sets: readonly I[],
  check: SetCheck<I, S>,
): Checked<S[]> {
  const checked: S[] = [];

  for (const [index, input] of sets.entries()) {
    const result = check(kind, input);

    if (!result.ok)
      return refuse("sets." + String(index) + "." + result.issue.path, result.issue.message);

    checked.push(result.value);
  }

  return { ok: true, value: checked };
}

/** Checks the sets of every entry; issue paths read exercises.<n>.sets.<m>.<field>. */
export function checkEntries<I extends SetInput, E extends Readonly<{ sets: readonly I[] }>, S>(
  entries: readonly Kinded<E>[],
  check: SetCheck<I, S>,
): Checked<(Omit<E, "sets"> & { readonly sets: S[] })[]> {
  const checked: (Omit<E, "sets"> & { readonly sets: S[] })[] = [];

  for (const [index, { entry, kind }] of entries.entries()) {
    const sets = checkSets(kind, entry.sets, check);

    if (!sets.ok)
      return refuse("exercises." + String(index) + "." + sets.issue.path, sets.issue.message);

    checked.push({ ...entry, sets: sets.value });
  }

  return { ok: true, value: checked };
}
