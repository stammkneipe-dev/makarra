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

/** Load moved: reps × weight; a time set (duration_s) moves nothing, it is a hold. */
export function setTonnage(
  set: Readonly<{ reps: number; weight_kg: number; duration_s: number | null }>,
): number {
  return set.duration_s === null ? set.reps * set.weight_kg : 0;
}

/** Rep sets only: a time set has reps 1 and no one-rep max (issue #93). */
export function repSets<S extends Readonly<{ duration_s: number | null }>>(
  sets: readonly S[],
): S[] {
  return sets.filter((set) => set.duration_s === null);
}
