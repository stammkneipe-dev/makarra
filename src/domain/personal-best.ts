import type { PersonalBest, SetSnapshot } from "../types";
import { epleyOneRepMax } from "./one-rep-max";

type EpleySnapshot = Readonly<SetSnapshot & { epley_1rm: number }>;

function beatsWeightBest(
  candidate: Readonly<SetSnapshot>,
  incumbent: Readonly<SetSnapshot>,
): boolean {
  if (candidate.weight_kg !== incumbent.weight_kg) {
    return candidate.weight_kg > incumbent.weight_kg;
  }

  if (candidate.reps !== incumbent.reps) {
    return candidate.reps > incumbent.reps;
  }

  return candidate.performed_on > incumbent.performed_on;
}

function beatsRepsBest(
  candidate: Readonly<SetSnapshot>,
  incumbent: Readonly<SetSnapshot>,
): boolean {
  if (candidate.reps !== incumbent.reps) {
    return candidate.reps > incumbent.reps;
  }

  if (candidate.weight_kg !== incumbent.weight_kg) {
    return candidate.weight_kg > incumbent.weight_kg;
  }

  return candidate.performed_on > incumbent.performed_on;
}

function beatsEpleyBest(candidate: EpleySnapshot, incumbent: EpleySnapshot): boolean {
  if (candidate.epley_1rm !== incumbent.epley_1rm) {
    return candidate.epley_1rm > incumbent.epley_1rm;
  }

  return candidate.performed_on > incumbent.performed_on;
}

export function personalBest(
  exerciseId: string,
  sets: readonly Readonly<SetSnapshot>[],
): PersonalBest {
  let bestWeight: Readonly<SetSnapshot> | null = null;
  let bestReps: Readonly<SetSnapshot> | null = null;
  let bestEpley: EpleySnapshot | null = null;

  for (const set of sets) {
    if (bestWeight === null || beatsWeightBest(set, bestWeight)) {
      bestWeight = set;
    }

    if (bestReps === null || beatsRepsBest(set, bestReps)) {
      bestReps = set;
    }

    const epley = epleyOneRepMax(set.weight_kg, set.reps);

    // Ties are judged on the rounded estimate, because that is the number the response reports.
    if (epley !== null) {
      const candidate: EpleySnapshot = { ...set, epley_1rm: epley };

      if (bestEpley === null || beatsEpleyBest(candidate, bestEpley)) {
        bestEpley = candidate;
      }
    }
  }

  return {
    exercise_id: exerciseId,
    best_weight: bestWeight,
    best_reps: bestReps,
    best_epley: bestEpley,
  };
}
