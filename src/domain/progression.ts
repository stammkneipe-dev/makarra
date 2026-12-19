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

/** Reps every work set must reach before the load goes up. */
const REP_CEILING = 12;

/** The higher ceiling when the next available load is a big jump (ADR-038). */
const BIG_JUMP_REP_CEILING = 15;

/** The default step without a weight list, and the largest step that is never "big". */
const STEP_KG = 2.5;

/** A step above both STEP_KG and this share of the current load counts as big. */
const BIG_JUMP_SHARE = 0.1;

type NextLoad =
  | { readonly kind: "load"; readonly weight_kg: number; readonly ceiling: number }
  | { readonly kind: "top" };

/**
 * The next load and the reps that earn it (ADR-038). Without a ladder: current + 2.5 kg at 12 reps.
 * With one: the heaviest load above the current one and at most 2.5 kg over it; when the ladder has
 * none, the next load above, which a big jump earns only at 15 reps. top: nothing heavier exists.
 */
function nextLoad(current: number, ladder: readonly number[] | undefined): NextLoad {
  if (ladder === undefined || ladder.length === 0)
    return { kind: "load", weight_kg: current + STEP_KG, ceiling: REP_CEILING };

  const above = ladder.filter((load) => load > current + WEIGHT_MATCH_EPSILON_KG);
  const next = above.at(0);

  if (next === undefined) return { kind: "top" };

  const withinStep = above.filter((load) => load <= current + STEP_KG + WEIGHT_MATCH_EPSILON_KG);
  const pick = withinStep.at(-1);

  if (pick !== undefined) return { kind: "load", weight_kg: pick, ceiling: REP_CEILING };

  const big =
    next - current > Math.max(STEP_KG, current * BIG_JUMP_SHARE) + WEIGHT_MATCH_EPSILON_KG;

  return { kind: "load", weight_kg: next, ceiling: big ? BIG_JUMP_REP_CEILING : REP_CEILING };
}

/**
 * Reads work sets only; set_number in the output counts them from 1, past any warm-ups (ADR-009).
 * Time sets get longer holds: a repeat whose sets carry duration_s. ladder is every load the
 * active gym has for this exercise (ADR-038); without it the step is a fixed 2.5 kg.
 */
export function suggestProgression(
  latestSets: readonly Readonly<SetSnapshot>[],
  ladder?: readonly number[],
): Progression {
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
  const next = nextLoad(lightest, ladder);
  // At the top of the ladder every set keeps adding reps.
  const ceiling = next.kind === "top" ? Number.POSITIVE_INFINITY : next.ceiling;

  if (next.kind === "load" && sets.every((set) => set.reps >= ceiling)) {
    return { kind: "add_weight", weight_kg: next.weight_kg, reps: 8, sets: sets.length };
  }

  return {
    kind: "add_reps",
    weight_kg: lightest,
    targets: sets.map((set, index) => ({
      set_number: index + 1,
      reps: set.reps < ceiling ? set.reps + 1 : set.reps,
    })),
  };
}
