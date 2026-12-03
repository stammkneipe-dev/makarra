import type { E1rmEstimate } from "../muscle-types";

type LiftSet = Readonly<{ set_number: number; reps: number; weight_kg: number }>;

/** Epley, rounded to 2 decimals; null outside reps 1..12 or without load. */
export function epleyOneRepMax(weightKg: number, reps: number): number | null {
  if (reps < 1 || reps > 12 || weightKg <= 0) return null;

  return Math.round(weightKg * (1 + reps / 30) * 100) / 100;
}

/** The highest estimate; on a tie the set with the lower set_number. */
export function bestEstimate(sets: readonly LiftSet[]): E1rmEstimate | null {
  let best: E1rmEstimate | null = null;

  for (const set of sets) {
    const e1rm = epleyOneRepMax(set.weight_kg, set.reps);

    if (e1rm === null) continue;

    if (
      best === null ||
      e1rm > best.e1rm_kg ||
      (e1rm === best.e1rm_kg && set.set_number < best.set_number)
    ) {
      best = {
        e1rm_kg: e1rm,
        set_number: set.set_number,
        reps: set.reps,
        weight_kg: set.weight_kg,
      };
    }
  }

  return best;
}

export function setTonnage(set: Readonly<{ reps: number; weight_kg: number }>): number {
  return set.reps * set.weight_kg;
}
