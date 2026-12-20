import type { SeriesPlan } from "../domain/plan-series";
import type { NewPlanExercise, NewPlanSet } from "./plans";
import type { SeriesSource } from "./plan-series-reads";

type ProgramSource = Extract<SeriesSource, { readonly kind: "program" }>;

type RunRef = ProgramSource["run"];

type WorkoutRef = RunRef["workouts"][number];

function workoutIndex(run: Readonly<RunRef>, sourcePlan: Readonly<SeriesPlan> | undefined): number {
  const session = sourcePlan?.program_session ?? null;

  if (session === null || run.workouts.length === 0) return 0;

  return (session - 1) % run.workouts.length;
}

/** The workout copy with the new exercise list at one A/B position. */
function updatedWorkouts(
  run: Readonly<RunRef>,
  index: number,
  exercises: readonly Readonly<NewPlanExercise>[],
): WorkoutRef[] {
  const workouts: WorkoutRef[] = [...run.workouts];
  const current = workouts[index];

  if (current !== undefined)
    workouts[index] = {
      ...current,
      exercise_ids: exercises.map((exercise) => exercise.exercise_id),
      supersets: exercises.map((exercise) => exercise.superset ?? null),
    };

  return workouts;
}

function stateInserts(
  db: Readonly<D1Database>,
  runId: string,
  exercises: readonly Readonly<NewPlanExercise>[],
): D1PreparedStatement[] {
  return exercises.map((exercise) => {
    const first = exercise.sets[0];

    const warmups = (exercise.warmup_sets ?? []).map((set: Readonly<NewPlanSet>) => ({
      reps: set.reps,
      weight_kg: set.weight_kg ?? null,
      rest_seconds: set.rest_seconds ?? 120,
    }));

    return db
      .prepare(
        "INSERT INTO program_run_exercises (run_id, exercise_id, sets, reps, rest_seconds," +
          " duration_s, distance_m, level, main, progression, warmup_sets, start_weight_kg," +
          " weight_kg, last_lifted_kg, fail_streak)" +
          " SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 0, ?9, ?10, ?11, ?11, NULL, 0" +
          " WHERE NOT EXISTS (SELECT 1 FROM program_run_exercises WHERE run_id = ?1 AND exercise_id = ?2)",
      )
      .bind(
        runId,
        exercise.exercise_id,
        exercise.sets.length,
        first?.reps ?? 1,
        first?.rest_seconds ?? 120,
        first?.duration_s ?? null,
        first?.distance_m ?? null,
        first?.level ?? null,
        JSON.stringify({ kind: "none" }),
        JSON.stringify(warmups),
        first?.weight_kg ?? null,
      );
  });
}

function stateDeletes(
  db: Readonly<D1Database>,
  runId: string,
  oldIds: readonly string[],
  newIds: readonly string[],
  stillUsed: readonly string[],
): D1PreparedStatement[] {
  const statements: D1PreparedStatement[] = [];

  for (const oldId of oldIds)
    if (!newIds.includes(oldId) && !stillUsed.includes(oldId))
      statements.push(
        db
          .prepare("DELETE FROM program_run_exercises WHERE run_id = ?1 AND exercise_id = ?2")
          .bind(runId, oldId),
      );

  return statements;
}

/** The run's workout copy and exercise state for a permanent exercise replacement. */
export function programExerciseStatements(
  db: Readonly<D1Database>,
  source: Readonly<ProgramSource>,
  sourcePlan: Readonly<SeriesPlan> | undefined,
  exercises: readonly Readonly<NewPlanExercise>[],
  nowIso: string,
): D1PreparedStatement[] {
  const { run } = source;
  const index = workoutIndex(run, sourcePlan);
  const oldIds = run.workouts[index]?.exercise_ids ?? [];
  const newIds = exercises.map((exercise) => exercise.exercise_id);
  const workouts = updatedWorkouts(run, index, exercises);
  const stillUsed = workouts.flatMap((workout) => workout.exercise_ids);

  return [
    db
      .prepare(
        "UPDATE program_runs SET workouts = ?2, updated_at = ?3 WHERE id = ?1 AND updated_at = ?4",
      )
      .bind(run.id, JSON.stringify(workouts), nowIso, run.updated_at),
    ...stateInserts(db, run.id, exercises),
    ...stateDeletes(db, run.id, oldIds, newIds, stillUsed),
  ];
}
