import type {
  ProgramRun,
  ProgramRunExercise,
  ProgramRunStatus,
  RunWorkout,
} from "../program-types";
import type { DateString, Weekday } from "../types";
import type { NamedState } from "./program-progression";
import { programSummary } from "./program-progression";
import type { OpenPlan, RunCopy } from "./programs";
import { isDeload, nextNumber, sessionsTotal, weekOf, workoutTitle } from "./programs";

/** A program_runs row as the read model sees it. */
export type StoredRun = {
  readonly id: string;
  readonly client_request_id: string | null;
  readonly program_id: string | null;
  readonly title: string;
  readonly workouts: RunCopy["workouts"];
  readonly sessions_per_week: number;
  readonly weeks: number;
  readonly deload_week: number | null;
  readonly deload_load_percent: number;
  readonly weekdays: readonly Weekday[];
  readonly progressive: boolean;
  readonly status: ProgramRunStatus;
  readonly sessions_done: number;
  readonly started_on: DateString;
  readonly finished_on: DateString | null;
  readonly dismissed_at: string | null;
  readonly created_at: string;
  readonly updated_at: string;
};

/** A run with its exercise states and the volume of each counted session. */
export type LoadedRun = {
  readonly run: StoredRun;
  readonly exercises: readonly NamedState[];
  readonly volumes: readonly number[];
};

function runExercise(state: Readonly<NamedState>): ProgramRunExercise {
  return {
    exercise_id: state.exercise_id,
    exercise_name: state.exercise_name,
    exercise_name_de: state.exercise_name_de,
    exercise_display_name: state.exercise_display_name,
    sets: state.sets,
    reps: state.reps,
    rest_seconds: state.rest_seconds,
    duration_s: state.duration_s,
    distance_m: state.distance_m,
    level: state.level,
    main: state.main,
    progression: { ...state.progression },
    warmup_sets: state.warmup_sets.map((set) => ({ ...set })),
    start_weight_kg: state.start_weight_kg,
    weight_kg: state.weight_kg,
    last_lifted_kg: state.last_lifted_kg,
    fail_streak: state.fail_streak,
  };
}

export function copyWorkouts(workouts: RunCopy["workouts"]): RunWorkout[] {
  const copy: RunWorkout[] = [];

  for (const workout of workouts)
    copy.push({
      title: workout.title,
      exercise_ids: [...workout.exercise_ids],
      supersets: workout.exercise_ids.map((_, index) => workout.supersets?.[index] ?? null),
    });

  return copy;
}

/** The JSON of a run. open are the run's planned plans from today on, in date order. */
export function runView(loaded: Readonly<LoadedRun>, open: readonly OpenPlan[]): ProgramRun {
  const { run } = loaded;
  const number = nextNumber(run.sessions_done, run.status, sessionsTotal(run));
  const plan = number === null ? undefined : open.find((entry) => entry.program_session === number);
  const sessions = loaded.volumes.map((volume) => ({ volume_kg: volume }));

  return {
    id: run.id,
    client_request_id: run.client_request_id,
    program_id: run.program_id,
    title: run.title,
    status: run.status,
    weekdays: run.weekdays,
    progressive: run.progressive,
    sessions_per_week: run.sessions_per_week,
    weeks: run.weeks,
    deload_week: run.deload_week,
    sessions_done: run.sessions_done,
    sessions_total: sessionsTotal(run),
    started_on: run.started_on,
    finished_on: run.finished_on,
    next:
      number === null
        ? null
        : {
            number,
            week: weekOf(run, number),
            workout_title: workoutTitle(run, number),
            deload: isDeload(run, number),
            plan_id: plan?.id ?? null,
            planned_on: plan?.planned_on ?? null,
          },
    workouts: copyWorkouts(run.workouts),
    exercises: loaded.exercises.map(runExercise),
    summary: run.status === "completed" ? programSummary(loaded.exercises, sessions) : null,
    created_at: run.created_at,
    updated_at: run.updated_at,
  };
}
