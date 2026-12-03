import type { DateString, TemplateWeights, Weekday } from "../types";
import { addDays, isoWeekday } from "./dates";
import type { Interval } from "./set-kind";

/** How many days ahead, today included, a routine keeps planned. */
export const ROUTINE_HORIZON_DAYS = 7;

/** A template target set. A cardio set has duration_s; its interval is copied as it is. */
export type RoutineSet = Interval & {
  readonly reps: number;
  readonly weight_kg: number | null;
  readonly rest_seconds: number;
  readonly warmup: boolean;
};

export type RoutineExercise = {
  readonly exercise_id: string;
  readonly notes: string | null;
  /** Copied as it is (ADR-012); the app alternates the group. */
  readonly superset: number | null;
  /** Copied as they are, also on progressive routines (ADR-009); the app adapts the ramp. */
  readonly warmup_sets: readonly RoutineSet[];
  readonly sets: readonly RoutineSet[];
};

export type Routine = {
  readonly id: string;
  readonly title: string;
  readonly weekdays: readonly Weekday[];
  readonly weights: TemplateWeights;
  readonly paused: boolean;
  readonly exercises: readonly RoutineExercise[];
};

/** The heaviest weight of the last strength session that had the exercise. */
export type LastWeight = { readonly exercise_id: string; readonly weight_kg: number };

export type RoutinePlan = {
  readonly templateId: string;
  readonly plannedOn: DateString;
  readonly title: string;
  readonly exercises: readonly RoutineExercise[];
};

/** A strength set at the last weight; a cardio set keeps its duration, level, and no weight. */
function progressed(set: RoutineSet, weightKg: number): RoutineSet {
  return set.duration_s === null ? { ...set, weight_kg: weightKg } : set;
}

/** The routine's exercises with each strength set at the exercise's last weight, when progressive and known. */
function plannedExercises(
  routine: Readonly<Routine>,
  lastWeights: readonly LastWeight[],
): RoutineExercise[] {
  return routine.exercises.map((exercise) => {
    const last =
      routine.weights === "progressive"
        ? lastWeights.find((entry) => entry.exercise_id === exercise.exercise_id)
        : undefined;

    if (last === undefined) return exercise;

    return {
      exercise_id: exercise.exercise_id,
      notes: exercise.notes,
      superset: exercise.superset,
      warmup_sets: exercise.warmup_sets,
      sets: exercise.sets.map((set) => progressed(set, last.weight_kg)),
    };
  });
}

/**
 * The plans a routine still owes for today and the next six Berlin days. A day in `handled` was
 * planned before, so a plan the user deleted stays deleted.
 */
export function routinePlans(
  today: DateString,
  routine: Readonly<Routine>,
  handled: readonly DateString[],
  lastWeights: readonly LastWeight[],
): RoutinePlan[] {
  if (routine.paused || routine.weekdays.length === 0 || routine.exercises.length === 0) return [];

  const plans: RoutinePlan[] = [];

  for (let offset = 0; offset < ROUTINE_HORIZON_DAYS; offset += 1) {
    const day = addDays(today, offset);

    if (!routine.weekdays.includes(isoWeekday(day)) || handled.includes(day)) continue;

    plans.push({
      templateId: routine.id,
      plannedOn: day,
      title: routine.title,
      exercises: plannedExercises(routine, lastWeights),
    });
  }

  return plans;
}
