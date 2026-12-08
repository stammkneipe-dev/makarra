import type {
  ExerciseMuscle,
  Muscle,
  MuscleSummary,
  MuscleVolume,
  MuscleWeek,
  MuscleWeekVolume,
} from "../muscle-types";
import type { DateString } from "../types";
import type { WeekSpan } from "./dates";
import { isoWeekStart } from "./dates";
import { MUSCLES, muscleWeights } from "./muscles";
import { setTonnage } from "./one-rep-max";

/** One work set of a strength exercise; warm-ups never reach the domain. A time set counts as a hard set. */
export type VolumeSet = Readonly<{
  performed_on: DateString;
  reps: number;
  weight_kg: number;
  duration_s: number | null;
  muscles: readonly ExerciseMuscle[];
  muscle_group: string;
}>;

type Tally = Readonly<{ sets: number; direct_sets: number; tonnage: number }>;

type WeekTally = Readonly<{
  muscles: Readonly<Partial<Record<Muscle, Tally>>>;
  unassigned: number;
  trained: boolean;
}>;

const EMPTY_WEEK: WeekTally = { muscles: {}, unassigned: 0, trained: false };

function round1(value: number): number {
  return Math.round(value * 10) / 10;
}

function addSet(week: WeekTally, set: VolumeSet): WeekTally {
  const weights = muscleWeights(set.muscles, set.muscle_group);
  const muscles = { ...week.muscles };

  for (const { muscle, weight } of weights) {
    const tally = muscles[muscle] ?? { sets: 0, direct_sets: 0, tonnage: 0 };
    const direct = weight === 1;

    muscles[muscle] = {
      sets: tally.sets + weight,
      direct_sets: tally.direct_sets + (direct ? 1 : 0),
      tonnage: tally.tonnage + (direct ? setTonnage(set) : 0),
    };
  }

  return { muscles, unassigned: week.unassigned + (weights.length === 0 ? 1 : 0), trained: true };
}

function toWeek(span: WeekSpan, tally: WeekTally): MuscleWeek {
  return {
    week_start: span.week_start,
    week_end: span.week_end,
    muscles: MUSCLES.flatMap((muscle) => {
      const found = tally.muscles[muscle];

      return found === undefined
        ? []
        : [
            {
              muscle,
              sets: found.sets,
              direct_sets: found.direct_sets,
              tonnage_kg: Math.round(found.tonnage),
            },
          ];
    }),
    unassigned_sets: tally.unassigned,
  };
}

type WeekSets = Readonly<{ muscles: readonly Readonly<MuscleWeekVolume>[] }>;

function setsOf(week: WeekSets, muscle: Muscle): number {
  return week.muscles.find((entry) => entry.muscle === muscle)?.sets ?? 0;
}

/**
 * The last week against the mean of the earlier ones, counted from the first trained week.
 * A mean that rounds to 0 is null: "Ø 0" would read as a habit of zero sets.
 */
function summarize(weeks: readonly WeekSets[], trained: readonly boolean[]): MuscleSummary[] {
  const firstTrained = trained.indexOf(true);
  const earlier = firstTrained === -1 ? [] : weeks.slice(firstTrained, -1);
  const current = weeks.at(-1);

  return MUSCLES.map((muscle) => {
    let total = 0;

    for (const week of earlier) total += setsOf(week, muscle);

    const average = earlier.length === 0 ? 0 : round1(total / earlier.length);

    return {
      muscle,
      current_sets: current === undefined ? 0 : round1(setsOf(current, muscle)),
      average_sets: average === 0 ? null : average,
      weeks_averaged: earlier.length,
    };
  });
}

/** Weighted sets per muscle and ISO week (ADR-011). Sets outside the spans drop out. */
export function muscleVolume(spans: readonly WeekSpan[], sets: readonly VolumeSet[]): MuscleVolume {
  const tallies = new Map<DateString, WeekTally>();

  for (const span of spans) tallies.set(span.week_start, EMPTY_WEEK);

  for (const set of sets) {
    const start = isoWeekStart(set.performed_on);
    const week = tallies.get(start);

    if (week !== undefined) tallies.set(start, addSet(week, set));
  }

  const weeks: MuscleWeek[] = [];
  const trained: boolean[] = [];

  for (const span of spans) {
    const tally = tallies.get(span.week_start) ?? EMPTY_WEEK;

    weeks.push(toWeek(span, tally));
    trained.push(tally.trained);
  }

  return { weeks, summary: summarize(weeks, trained) };
}
