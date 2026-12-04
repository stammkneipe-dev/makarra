import type { Progression, SetSnapshot } from "../types";

const WEIGHT_MATCH_EPSILON_KG = 0.001;

/** A time exercise adds 5 s per session to every set; it never suggests more weight (issue #93). */
export const TIME_STEP_S = 5;

type TimedSnapshot = Readonly<SetSnapshot> & { readonly duration_s: number };

function timed(sets: readonly Readonly<SetSnapshot>[]): TimedSnapshot[] | undefined {
  const held: TimedSnapshot[] = [];

  for (const set of sets) {
    if (set.duration_s === null) return undefined;

    held.push({ ...set, duration_s: set.duration_s });
  }

  return held;
}

/** Same weights, each hold 5 s longer, as a repeat so an older app still reads it. */
function longerHolds(sets: readonly TimedSnapshot[]): Progression {
  return {
    kind: "repeat",
    sets: sets.map((set, index) => ({
      set_number: index + 1,
      reps: 1,
      weight_kg: set.weight_kg,
      duration_s: set.duration_s + TIME_STEP_S,
    })),
  };
}

/**
 * Reads work sets only; set_number in the output counts them from 1, past any warm-ups (ADR-009).
 * Time sets get longer holds: a repeat whose sets carry duration_s.
 */
export function suggestProgression(latestSets: readonly Readonly<SetSnapshot>[]): Progression {
  if (latestSets.length === 0) {
    return { kind: "no_history", sets: 3, reps: 8 };
  }

  const sets = latestSets.toSorted((left, right) => left.set_number - right.set_number);
  const held = timed(sets);

  if (held !== undefined) return longerHolds(held);
  const weights = sets.map((set) => set.weight_kg);
  const lightest = Math.min(...weights);
  const heaviest = Math.max(...weights);

  // The span between lightest and heaviest, not adjacent pairs, decides whether the weights match.
  if (heaviest - lightest >= WEIGHT_MATCH_EPSILON_KG) {
    return {
      kind: "repeat",
      sets: sets.map((set, index) => ({
        set_number: index + 1,
        reps: set.reps,
        weight_kg: set.weight_kg,
      })),
    };
  }

  // The group's shared weight is the lightest set, so a suggestion never adds hidden load.
  if (sets.every((set) => set.reps >= 12)) {
    return { kind: "add_weight", weight_kg: lightest + 2.5, reps: 8, sets: sets.length };
  }

  return {
    kind: "add_reps",
    weight_kg: lightest,
    targets: sets.map((set, index) => ({
      set_number: index + 1,
      reps: set.reps < 12 ? set.reps + 1 : set.reps,
    })),
  };
}
