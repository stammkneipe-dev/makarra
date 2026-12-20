// Available weights of a gym (ADR-038): ranges per equipment id, optionally per exercise, and the
// ladder of loads they make. Barbells keep the plate calculator (ADR-029) and have no ranges here.

import type { EquipmentId, EquipmentNeeds } from "./equipment";

/** min, min + step, … up to max, all in kg. */
export type WeightRange = {
  readonly min_kg: number;
  readonly max_kg: number;
  readonly step_kg: number;
};

/** Ranges for one equipment id; with exercise_id they apply to that exercise only. */
export type GymWeights = {
  readonly equipment: EquipmentId;
  readonly exercise_id: string | null;
  readonly ranges: readonly WeightRange[];
};

/** Ids whose loads come from plates or the body, never from a list of ranges. */
export const NO_RANGES: readonly EquipmentId[] = ["barbell", "ez_bar", "trap_bar"];

function grams(kg: number): number {
  return Math.round(kg * 1000);
}

/** Every load the ranges make, ascending, no duplicates. Works in grams so steps cannot drift. */
export function weightLadder(ranges: readonly WeightRange[]): number[] {
  const loads = new Set<number>();

  for (const range of ranges) {
    const min = grams(range.min_kg);
    const max = grams(range.max_kg);
    const step = grams(range.step_kg);

    if (step <= 0 || max < min) continue;

    for (let load = min; load <= max; load += step) loads.add(load);
  }

  return [...loads].toSorted((left, right) => left - right).map((load) => load / 1000);
}

/**
 * The ranges that set an exercise's loads: an entry for the exercise itself first, else the first
 * id of its needs, group by group, that has an entry. undefined means "no list": suggestions keep
 * the fixed 2.5 kg step.
 */
export function weightsFor(
  exerciseId: string,
  needs: EquipmentNeeds | undefined,
  weights: readonly GymWeights[],
): readonly WeightRange[] | undefined {
  const own = weights.find((entry) => entry.exercise_id === exerciseId);

  if (own !== undefined) return own.ranges;

  for (const group of needs ?? [])
    for (const id of group) {
      const entry = weights.find((item) => item.exercise_id === null && item.equipment === id);

      if (entry !== undefined) return entry.ranges;
    }

  return undefined;
}
