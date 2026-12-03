import type { ExerciseMuscle, Muscle } from "../muscle-types";

export const MUSCLES: readonly Muscle[] = [
  "chest",
  "back",
  "shoulders",
  "biceps",
  "triceps",
  "forearms",
  "quads",
  "hamstrings",
  "glutes",
  "calves",
  "abs",
];

/** free-exercise-db muscle values mapped onto the taxonomy. scripts/seed-exercises.mjs uses this table. */
export const SOURCE_MUSCLES: ReadonlyMap<string, Muscle> = new Map<string, Muscle>([
  ["chest", "chest"],
  ["lats", "back"],
  ["middle back", "back"],
  ["lower back", "back"],
  ["traps", "back"],
  ["shoulders", "shoulders"],
  ["neck", "shoulders"],
  ["biceps", "biceps"],
  ["triceps", "triceps"],
  ["forearms", "forearms"],
  ["quadriceps", "quads"],
  ["hamstrings", "hamstrings"],
  ["glutes", "glutes"],
  ["abductors", "glutes"],
  ["adductors", "glutes"],
  ["calves", "calves"],
  ["abdominals", "abs"],
]);

// Mostly stabilizers as secondary muscles in the snapshot (ADR-011).
const IGNORED_SECONDARY: ReadonlySet<string> = new Set([
  "forearms",
  "calves",
  "abdominals",
  "lower back",
]);

// Old coarse groups that still name one muscle; arms and legs do not, so they stay unassigned.
const GROUP_FALLBACK: ReadonlyMap<string, Muscle> = new Map<string, Muscle>([["core", "abs"]]);

export function muscleOfSource(source: string): Muscle | undefined {
  return SOURCE_MUSCLES.get(source);
}

export function countsAsSecondary(source: string): boolean {
  return !IGNORED_SECONDARY.has(source);
}

export function isMuscle(value: string): value is Muscle {
  return MUSCLES.some((muscle) => muscle === value);
}

export type MuscleWeight = { readonly muscle: Muscle; readonly weight: 1 | 0.5 };

/** The muscle an exercise without muscles counts for: a taxonomy id itself, core as abs. */
export function fallbackMuscle(muscleGroup: string): Muscle | undefined {
  if (isMuscle(muscleGroup)) return muscleGroup;

  return GROUP_FALLBACK.get(muscleGroup);
}

/** Primary counts 1, secondary 0.5, the maximum per muscle. Without muscles only a taxonomy group counts. */
export function muscleWeights(
  muscles: readonly Readonly<ExerciseMuscle>[],
  muscleGroup: string,
): readonly MuscleWeight[] {
  if (muscles.length === 0) {
    const fallback = fallbackMuscle(muscleGroup);

    return fallback === undefined ? [] : [{ muscle: fallback, weight: 1 }];
  }

  const weights = new Map<Muscle, 1 | 0.5>();

  for (const entry of muscles) {
    const weight = entry.role === "primary" ? 1 : 0.5;

    if ((weights.get(entry.muscle) ?? 0) < weight) weights.set(entry.muscle, weight);
  }

  return MUSCLES.flatMap((muscle) => {
    const weight = weights.get(muscle);

    return weight === undefined ? [] : [{ muscle, weight }];
  });
}
