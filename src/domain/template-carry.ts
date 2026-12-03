import type { RoutineExercise } from "./routines";

/** A warm-up target set as a create body carries it. */
type WarmupBody = Readonly<{
  reps?: number | undefined;
  weight_kg?: number | null | undefined;
  rest_seconds?: number | undefined;
}>;

type Incoming = Readonly<{
  exercise_id: string;
  superset?: number | null | undefined;
  warmup_sets?: readonly WarmupBody[] | undefined;
}>;

type Carried = { readonly superset: number | null; readonly warmup_sets: readonly WarmupBody[] };

function storedWarmups(exercise: Readonly<RoutineExercise> | undefined): WarmupBody[] {
  return (exercise?.warmup_sets ?? []).map((set) => ({
    reps: set.reps,
    weight_kg: set.weight_kg,
    rest_seconds: set.rest_seconds,
  }));
}

/**
 * An old app sends PATCH /api/templates/:id exercises without warmup_sets and superset. When no
 * incoming exercise has either key, each one takes the stored warm-ups and superset number of the
 * exercise with the same id and the same occurrence (second squat to second squat). A new app
 * always sends both keys and can clear.
 */
export function carryOver<E extends Incoming>(
  stored: readonly RoutineExercise[],
  incoming: readonly E[],
): (E & Carried)[] {
  const fromNewApp = incoming.some(
    (exercise) => exercise.warmup_sets !== undefined || exercise.superset !== undefined,
  );

  const seen = new Map<string, number>();

  return incoming.map((exercise) => {
    if (fromNewApp)
      return Object.assign({}, exercise, {
        superset: exercise.superset ?? null,
        warmup_sets: exercise.warmup_sets ?? [],
      });

    const occurrence = seen.get(exercise.exercise_id) ?? 0;
    const matches = stored.filter((candidate) => candidate.exercise_id === exercise.exercise_id);

    seen.set(exercise.exercise_id, occurrence + 1);

    const match = matches[occurrence];

    return Object.assign({}, exercise, {
      superset: match?.superset ?? null,
      warmup_sets: storedWarmups(match),
    });
  });
}
