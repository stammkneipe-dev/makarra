import type { RoutineExercise } from "./routines";

/** A warm-up target set as a create body carries it. */
type WarmupBody = Readonly<{
  reps?: number | undefined;
  weight_kg?: number | null | undefined;
  rest_seconds?: number | undefined;
}>;

type Incoming = Readonly<{ exercise_id: string; warmup_sets?: readonly WarmupBody[] | undefined }>;

function storedWarmups(exercise: Readonly<RoutineExercise> | undefined): WarmupBody[] {
  return (exercise?.warmup_sets ?? []).map((set) => ({
    reps: set.reps,
    weight_kg: set.weight_kg,
    rest_seconds: set.rest_seconds,
  }));
}

/**
 * An old app sends PATCH /api/templates/:id exercises without warmup_sets. When no incoming
 * exercise has the key, each one takes the stored warm-ups of the exercise with the same id and
 * the same occurrence (second squat to second squat). A new app always sends the key and can clear.
 */
export function carryOver<E extends Incoming>(
  stored: readonly RoutineExercise[],
  incoming: readonly E[],
): (E & { readonly warmup_sets: readonly WarmupBody[] })[] {
  const fromNewApp = incoming.some((exercise) => exercise.warmup_sets !== undefined);
  const seen = new Map<string, number>();

  return incoming.map((exercise) => {
    if (fromNewApp) return Object.assign({}, exercise, { warmup_sets: exercise.warmup_sets ?? [] });

    const occurrence = seen.get(exercise.exercise_id) ?? 0;
    const matches = stored.filter((candidate) => candidate.exercise_id === exercise.exercise_id);

    seen.set(exercise.exercise_id, occurrence + 1);

    return Object.assign({}, exercise, { warmup_sets: storedWarmups(matches[occurrence]) });
  });
}
