import type { ProgramRunStatus } from "../program-types";
import type { DateString, Weekday } from "../types";
import { addDays, isoWeekday } from "./dates";
import type { NormalizedExercise, RunExerciseState } from "./program-progression";
import {
  heaviest,
  loadStep,
  outcome,
  progressed,
  roundDown,
  volumeKg,
} from "./program-progression";
import type { RoutineExercise, RoutineSet } from "./routines";
import { ROUTINE_HORIZON_DAYS } from "./routines";
import type { LoggedSet } from "./set-kind";

export type RunCopy = {
  readonly sessions_per_week: number;
  readonly weeks: number;
  readonly deload_week: number | null;
  readonly deload_load_percent: number;
  readonly workouts: readonly {
    readonly title: string;
    readonly exercise_ids: readonly string[];
    /** Superset number per exercise_ids entry (ADR-012); missing in runs started before 0014. */
    readonly supersets?: readonly (number | null)[] | undefined;
  }[];
};

export type ScheduledRun = RunCopy & {
  readonly sessions_done: number;
  readonly status: ProgramRunStatus;
  readonly weekdays: readonly Weekday[];
};

export function sessionsTotal(run: Readonly<RunCopy>): number {
  return run.weeks * run.sessions_per_week;
}

export function workoutIndex(run: Readonly<RunCopy>, number: number): number {
  return run.workouts.length === 0 ? 0 : (number - 1) % run.workouts.length;
}

/** Weeks count sessions, not calendar days: a week off leaves you in the same program week. */
export function weekOf(run: Readonly<RunCopy>, number: number): number {
  return Math.ceil(number / run.sessions_per_week);
}

export function isDeload(run: Readonly<RunCopy>, number: number): boolean {
  return run.deload_week !== null && weekOf(run, number) === run.deload_week;
}

export function nextNumber(
  sessionsDone: number,
  status: ProgramRunStatus,
  total: number,
): number | null {
  if (status !== "active" || sessionsDone >= total) return null;

  return sessionsDone + 1;
}

export function workoutTitle(run: Readonly<RunCopy>, number: number): string {
  return run.workouts[workoutIndex(run, number)]?.title ?? "Training";
}

function plannedWeight(
  run: Readonly<RunCopy>,
  state: Readonly<RunExerciseState>,
  number: number,
): number | null {
  if (state.weight_kg === null || !isDeload(run, number)) return state.weight_kg;

  return roundDown((state.weight_kg * run.deload_load_percent) / 100, loadStep(state.progression));
}

/** Warm-ups copied as they are, also in a deload week (ADR-009); the app adapts the ramp. */
function plannedWarmups(state: Readonly<RunExerciseState>): RoutineSet[] {
  const sets: RoutineSet[] = [];

  for (const warmup of state.warmup_sets)
    sets.push({ ...warmup, duration_s: null, distance_m: null, level: null, warmup: true });

  return sets;
}

/**
 * The target sets of session `number`, in workout order; cardio and time sets keep their interval
 * and no weight. Supersets and warm-ups are copied as stored: a cardio entry never has either.
 */
export function plannedExercises(
  run: Readonly<RunCopy>,
  exercises: readonly Readonly<RunExerciseState>[],
  number: number,
): RoutineExercise[] {
  const workout = run.workouts[workoutIndex(run, number)];
  const ids = workout?.exercise_ids ?? [];

  return ids.flatMap((id, index) => {
    const state = exercises.find((exercise) => exercise.exercise_id === id);

    if (state === undefined) return [];

    const cardio = state.duration_s !== null;

    const set = {
      reps: cardio ? 1 : state.reps,
      weight_kg: cardio ? null : plannedWeight(run, state, number),
      rest_seconds: state.rest_seconds,
      duration_s: state.duration_s,
      distance_m: cardio ? state.distance_m : null,
      level: cardio ? state.level : null,
      warmup: false,
    };

    return [
      {
        exercise_id: id,
        notes: null,
        superset: workout?.supersets?.[index] ?? null,
        warmup_sets: plannedWarmups(state),
        sets: Array.from({ length: state.sets }, () => set),
      },
    ];
  });
}

export type OpenPlan = {
  readonly id: string;
  readonly planned_on: DateString;
  readonly program_session: number | null;
};

export type ProgramSchedule = {
  readonly create: readonly { readonly planned_on: DateString; readonly number: number }[];
  readonly renumber: readonly { readonly plan_id: string; readonly number: number }[];
  readonly drop: readonly string[];
};

function newDays(
  today: DateString,
  weekdays: readonly Weekday[],
  handled: readonly DateString[],
): DateString[] {
  const days: DateString[] = [];

  for (let offset = 0; offset < ROUTINE_HORIZON_DAYS; offset += 1) {
    const day = addDays(today, offset);

    if (weekdays.includes(isoWeekday(day)) && !handled.includes(day)) days.push(day);
  }

  return days;
}

type Slot = { readonly planned_on: DateString; readonly plan_id: string | null };

/**
 * Open plans (planned, today or later, in date then creation order) and new weekday slots get the
 * numbers next, next + 1, …; whatever lands past the total is dropped or never created.
 */
export function programSchedule(
  today: DateString,
  run: Readonly<ScheduledRun>,
  handled: readonly DateString[],
  open: readonly OpenPlan[],
): ProgramSchedule {
  const next = nextNumber(run.sessions_done, run.status, sessionsTotal(run));
  const fresh = next === null ? [] : newDays(today, run.weekdays, handled);

  const slots: Slot[] = [
    ...open.map((plan) => ({ planned_on: plan.planned_on, plan_id: plan.id })),
    ...fresh.map((day) => ({ planned_on: day, plan_id: null })),
  ];

  // Stable sort: open plans keep their order ahead of a new slot on the same day.
  slots.sort((left, right) => left.planned_on.localeCompare(right.planned_on));

  const create: { planned_on: DateString; number: number }[] = [];
  const renumber: { plan_id: string; number: number }[] = [];
  const drop: string[] = [];
  const total = sessionsTotal(run);

  for (const [index, slot] of slots.entries()) {
    const number = next === null ? total + 1 : next + index;

    if (number > total) {
      if (slot.plan_id !== null) drop.push(slot.plan_id);
    } else if (slot.plan_id === null) create.push({ planned_on: slot.planned_on, number });
    else renumber.push({ plan_id: slot.plan_id, number });
  }

  return { create, renumber, drop };
}

export type LoggedExercise = { readonly exercise_id: string; readonly sets: readonly LoggedSet[] };

export type Advance = {
  readonly exercises: readonly RunExerciseState[];
  readonly sessions_done: number;
  readonly completed: boolean;
  readonly volume_kg: number;
};

/**
 * Counts one session as sessions_done + 1 and moves every exercise through its rule. An exercise in
 * `abandoned` (swapped out of the workout, issue #276) counts as absent: its partial sets neither
 * meet nor miss the target, so the program keeps its weight and fail streak.
 */
export function advanceRun(
  run: Readonly<RunCopy & { readonly sessions_done: number; readonly progressive: boolean }>,
  exercises: readonly Readonly<RunExerciseState>[],
  logged: readonly LoggedExercise[],
  abandoned: readonly string[] = [],
): Advance {
  const number = run.sessions_done + 1;
  const deload = isDeload(run, number);

  const updated = exercises.map((state) => {
    const sets = logged
      .filter((entry) => entry.exercise_id === state.exercise_id)
      .flatMap((entry) => entry.sets);

    const result = abandoned.includes(state.exercise_id) ? "absent" : outcome(state, sets);

    return progressed(
      state,
      result,
      { progressive: run.progressive, deload, heaviestKg: heaviest(sets) },
      sets,
    );
  });

  return {
    exercises: updated,
    sessions_done: number,
    completed: number >= sessionsTotal(run),
    volume_kg: volumeKg(logged.flatMap((entry) => entry.sets)),
  };
}

/** notes and superset belong to the entry in its workout, not to the exercise's targets. */
export type NewProgramExercise = NormalizedExercise & {
  readonly notes: string | null;
  readonly superset: number | null;
};

export type NewProgramWorkout = {
  readonly title: string;
  readonly exercises: readonly NewProgramExercise[];
};

/** An exercise that shows up more than once takes the targets and rule of its first entry. */
export function normalizeProgram(workouts: readonly NewProgramWorkout[]): NewProgramWorkout[] {
  const first = new Map<string, NewProgramExercise>();

  for (const workout of workouts)
    for (const exercise of workout.exercises)
      if (!first.has(exercise.exercise_id)) first.set(exercise.exercise_id, exercise);

  return workouts.map((workout) => ({
    title: workout.title,
    exercises: workout.exercises.map((exercise) => ({
      ...(first.get(exercise.exercise_id) ?? exercise),
      notes: exercise.notes,
      superset: exercise.superset,
    })),
  }));
}
