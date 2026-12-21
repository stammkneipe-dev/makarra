import type { ExerciseKind, SessionExercise, SetEntry, SetKind } from "../types";
import { setKindOf } from "./set-kind";

/** One work set, normalized for the local preview: no name, id, effort, level or warmup. */
export type SetPreviewEntry = {
  readonly kind: SetKind | "unknown";
  readonly reps: number | null;
  readonly weight_kg: number | null;
  readonly duration_s: number | null;
  readonly distance_m: number | null;
};

/** Catalog kind per exercise id; a missing id marks a set's kind unknown. */
export type SetPreviewRequest = {
  readonly catalog: Readonly<Record<string, ExerciseKind>>;
};

/** What the preview reads from a stored exercise; the mutable session entry stays outside. */
export type SetPreviewExercise = {
  readonly exercise_id: string;
  readonly exercise_measure: SessionExercise["exercise_measure"];
  readonly sets: readonly Readonly<SetEntry>[];
};

/** Catalog kind plus the exercise measure decide the set kind, exactly as stored sets do. */
function exerciseKind(
  exercise: Readonly<SetPreviewExercise>,
  catalog: Readonly<Record<string, ExerciseKind>>,
): SetKind | "unknown" {
  const kind = catalog[exercise.exercise_id];

  if (kind === undefined) return "unknown";

  return setKindOf({ kind, measure: exercise.exercise_measure }) ?? "unknown";
}

/** Drops reps=1 on holds and cardio, weight on cardio, and never reads level as watts. */
function previewSet(set: Readonly<SetEntry>, kind: SetKind | "unknown"): SetPreviewEntry {
  const interval = kind === "time" || kind === "cardio";

  return {
    kind,
    reps: interval ? null : set.reps,
    weight_kg: kind === "cardio" ? null : set.weight_kg,
    duration_s: set.duration_s,
    distance_m: set.distance_m,
  };
}

/** Work sets only, in stored order; warm-up sets and every non-interval field stay out. */
export function previewSets(
  exercises: readonly Readonly<SetPreviewExercise>[],
  catalog: Readonly<Record<string, ExerciseKind>>,
): SetPreviewEntry[] {
  const entries: SetPreviewEntry[] = [];

  for (const exercise of exercises) {
    const kind = exerciseKind(exercise, catalog);

    for (const set of exercise.sets) entries.push(previewSet(set, kind));
  }

  return entries;
}
