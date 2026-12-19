import type { Exercise } from "../exercise-types";
import type { Muscle } from "../muscle-types";
import type { GymFilter } from "./gyms";
import { gymHas, NO_GYM_FILTER } from "./gyms";
import { fallbackMuscle, MUSCLES } from "./muscles";

/**
 * What an exercise counts, which a swap must keep (issue #276): a strength exercise counts reps, a
 * time exercise holds seconds, cardio runs intervals. Bike never swaps: it is a workout of its own.
 */
export type ExerciseMode = "strength" | "time" | "cardio" | "bike";

/** One exercise the user has trained: the day of its latest session. */
export type ExerciseUse = {
  readonly exercise_id: string;
  readonly last_used_on: string;
};

/** A ranked swap candidate: the exercise, how many secondary muscles it shares, and when last used. */
export type SimilarExercise = {
  readonly exercise: Readonly<Exercise>;
  readonly shared_secondary: number;
  readonly last_used_on: string | null;
  /** False when the active gym lacks the exercise's equipment; it still appears, ranked later. */
  readonly available: boolean;
};

export function exerciseMode(exercise: Readonly<Exercise>): ExerciseMode {
  if (exercise.kind === "bike") return "bike";

  if (exercise.kind === "cardio") return "cardio";

  return exercise.measure === "time" ? "time" : "strength";
}

/** Primary muscles in taxonomy order; without any, the coarse muscle_group names one. */
export function primaryMuscles(exercise: Readonly<Exercise>): readonly Muscle[] {
  const named = exercise.muscles
    .filter((entry) => entry.role === "primary")
    .map((entry) => entry.muscle);

  if (named.length > 0) return MUSCLES.filter((muscle) => named.includes(muscle));

  const fallback = fallbackMuscle(exercise.muscle_group);

  return fallback === undefined ? [] : [fallback];
}

function secondaryMuscles(exercise: Readonly<Exercise>): ReadonlySet<Muscle> {
  return new Set(
    exercise.muscles.filter((entry) => entry.role === "secondary").map((entry) => entry.muscle),
  );
}

function sharedSecondary(current: Readonly<Exercise>, candidate: Readonly<Exercise>): number {
  const mine = secondaryMuscles(current);
  let shared = 0;

  for (const muscle of secondaryMuscles(candidate)) if (mine.has(muscle)) shared += 1;

  return shared;
}

function samePrimary(current: Readonly<Exercise>, candidate: Readonly<Exercise>): boolean {
  const mine = primaryMuscles(current);

  return primaryMuscles(candidate).some((muscle) => mine.includes(muscle));
}

/** Used before beats never used; a more recent day beats an older one. */
function byHistory(left: Readonly<SimilarExercise>, right: Readonly<SimilarExercise>): number {
  const used = Number(right.last_used_on !== null) - Number(left.last_used_on !== null);

  if (used !== 0) return used;

  const recency = (right.last_used_on ?? "").localeCompare(left.last_used_on ?? "");

  if (recency !== 0) return recency;

  const name = left.exercise.name.localeCompare(right.exercise.name);

  if (name === 0) return left.exercise.id.localeCompare(right.exercise.id);

  return name;
}

/**
 * Swap suggestions for `current` from the user's catalog and their training history (issue #276):
 * same primary muscle, same mode, not archived, not the exercise itself. What the active gym can do
 * comes first (#291, ADR-038), then more shared secondary muscles, then exercises used before, most recent
 * first, then name and id so equal candidates keep one order.
 */
export function similarExercises(
  current: Readonly<Exercise>,
  catalog: readonly Readonly<Exercise>[],
  history: readonly Readonly<ExerciseUse>[],
  gym: Readonly<GymFilter> = NO_GYM_FILTER,
): SimilarExercise[] {
  const mode = exerciseMode(current);
  const lastUsed = new Map(history.map((entry) => [entry.exercise_id, entry.last_used_on]));

  const ranked: SimilarExercise[] = [];

  for (const candidate of catalog) {
    if (candidate.id === current.id || candidate.archived_at !== null) continue;

    if (exerciseMode(candidate) !== mode || !samePrimary(current, candidate)) continue;

    ranked.push({
      exercise: candidate,
      shared_secondary: sharedSecondary(current, candidate),
      last_used_on: lastUsed.get(candidate.id) ?? null,
      available: gymHas(candidate, gym),
    });
  }

  return ranked.toSorted(
    (left, right) =>
      Number(right.available) - Number(left.available) ||
      right.shared_secondary - left.shared_secondary ||
      byHistory(left, right),
  );
}
