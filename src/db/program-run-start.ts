import type { Locale } from "../domain/locale";
import type { NormalizedExercise, RunExerciseState } from "../domain/program-progression";
import { startState } from "../domain/program-progression";
import type { RunCopy } from "../domain/programs";
import type { ProgressionRule } from "../program-types";
import type { Weekday } from "../types";
import { scheduleRun } from "./program-schedule";
import { endRun } from "./program-end";
import { loadRun } from "./program-runs";
import { lastSessionWeights } from "./routines";

/** What a run copies from a program or an earlier run. */
export type RunSource = {
  readonly program_id: string | null;
  readonly title: string;
  readonly workouts: RunCopy["workouts"];
  readonly sessions_per_week: number;
  readonly weeks: number;
  readonly deload_week: number | null;
  readonly deload_load_percent: number;
  readonly exercises: readonly NormalizedExercise[];
  /** Suggested start weights, used when the body names none: an earlier run's end weights. */
  readonly weights: readonly { readonly exercise_id: string; readonly weight_kg: number }[];
};

export type RunStart = {
  readonly id: string;
  readonly userId: string;
  readonly clientRequestId: string | null;
  readonly weekdays: readonly Weekday[];
  readonly progressive: boolean;
  readonly startWeights: readonly {
    readonly exercise_id: string;
    readonly weight_kg: number | null;
  }[];
  readonly replaceRunId: string | undefined;
  readonly today: string;
  readonly nowIso: string;
  readonly locale: Locale;
};

/** The parts of a Program a run copies. */
export type ProgramCopy = Omit<RunCopy, "workouts"> & {
  readonly id: string;
  readonly title: string;
  readonly workouts: readonly {
    readonly title: string;
    readonly exercises: readonly (NormalizedExercise & {
      readonly progression: Readonly<ProgressionRule>;
      readonly superset: number | null;
    })[];
  }[];
};

/** A program's copy: each exercise once, at its first entry (the program is normalized). */
export function programSource(program: Readonly<ProgramCopy>): RunSource {
  const exercises: NormalizedExercise[] = [];
  const workouts: { title: string; exercise_ids: string[]; supersets: (number | null)[] }[] = [];

  for (const workout of program.workouts) {
    const ids: string[] = [];
    const supersets: (number | null)[] = [];

    for (const exercise of workout.exercises) {
      ids.push(exercise.exercise_id);
      supersets.push(exercise.superset);

      if (!exercises.some((entry) => entry.exercise_id === exercise.exercise_id))
        exercises.push(exercise);
    }

    workouts.push({ title: workout.title, exercise_ids: ids, supersets });
  }

  return {
    program_id: program.id,
    title: program.title,
    workouts,
    sessions_per_week: program.sessions_per_week,
    weeks: program.weeks,
    deload_week: program.deload_week,
    deload_load_percent: program.deload_load_percent,
    exercises,
    weights: [],
  };
}

/** The same copy as an earlier own run, with its end weights as start weights. */
export async function repeatSource(
  db: Readonly<D1Database>,
  runId: string,
  userId: string,
  locale: Locale,
): Promise<RunSource | undefined> {
  const loaded = await loadRun(db, runId, userId, locale);

  if (loaded === undefined) return undefined;

  const { run } = loaded;
  const weights: { exercise_id: string; weight_kg: number }[] = [];

  for (const state of loaded.exercises)
    if (state.weight_kg !== null)
      weights.push({ exercise_id: state.exercise_id, weight_kg: state.weight_kg });

  return {
    ...run,
    exercises: loaded.exercises,
    weights,
  };
}

function exerciseInsert(
  db: Readonly<D1Database>,
  runId: string,
  state: Readonly<RunExerciseState>,
): D1PreparedStatement {
  return db
    .prepare(
      "INSERT INTO program_run_exercises (run_id, exercise_id, sets, reps, rest_seconds, duration_s," +
        " distance_m, level, main, progression, warmup_sets, start_weight_kg, weight_kg," +
        " last_lifted_kg, fail_streak) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, NULL, 0)",
    )
    .bind(
      runId,
      state.exercise_id,
      state.sets,
      state.reps,
      state.rest_seconds,
      state.duration_s,
      state.distance_m,
      state.level,
      state.main ? 1 : 0,
      JSON.stringify(state.progression),
      JSON.stringify(state.warmup_sets),
      state.start_weight_kg,
      state.weight_kg,
    );
}

/** Ends the replaced run, inserts the copy and its exercise states in one batch, then plans. */
export async function startRun(
  db: Readonly<D1Database>,
  source: Readonly<RunSource>,
  start: Readonly<RunStart>,
): Promise<void> {
  const ids = source.exercises.map((exercise) => exercise.exercise_id);
  const history = await lastSessionWeights(db, start.userId, ids);
  const suggested = source.weights.length > 0 ? source.weights : history;
  const states = startState(source.exercises, start.startWeights, suggested);

  if (start.replaceRunId !== undefined)
    await endRun(db, start.replaceRunId, start.today, start.nowIso);

  await db.batch([
    db
      .prepare(
        "INSERT INTO program_runs (id, user_id, client_request_id, program_id, title, workouts," +
          " sessions_per_week, weeks, deload_week, deload_load_percent, weekdays, progressive," +
          " started_on, created_at, updated_at)" +
          " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?14)",
      )
      .bind(
        start.id,
        start.userId,
        start.clientRequestId,
        source.program_id,
        source.title,
        JSON.stringify(source.workouts),
        source.sessions_per_week,
        source.weeks,
        source.deload_week,
        source.deload_load_percent,
        JSON.stringify(start.weekdays),
        start.progressive ? 1 : 0,
        start.today,
        start.nowIso,
      ),
    ...states.map((state) => exerciseInsert(db, start.id, state)),
  ]);

  await scheduleRun(db, start.userId, start.id, start.today, start.nowIso, start.locale);
}
