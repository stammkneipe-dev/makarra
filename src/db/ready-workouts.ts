// Built-in single workouts (ADR-037). Read-only: migrations own every row.

import type { z } from "zod";
import type { Locale } from "../domain/locale";
import { estimatedMinutes, requiredEquipment } from "../domain/workout-catalog";
import { readyWorkoutExerciseRowSchema, readyWorkoutRowSchema } from "../ready-workout-schemas";
import type { ReadyWorkout, ReadyWorkoutExercise } from "../ready-workout-types";
import { displayNameColumn, displayNameJoin } from "./exercise-display";

/** ?1 the locale; display_* fall back to the German texts like programs (ADR-019). */
const WORKOUT_SELECT =
  "SELECT w.id, w.title, w.description, coalesce(t.title, w.title) AS display_title," +
  " CASE WHEN t.workout_id IS NULL THEN w.description ELSE coalesce(t.description, w.description) END" +
  " AS display_description, w.categories FROM ready_workouts w" +
  " LEFT JOIN ready_workout_translations t ON t.workout_id = w.id AND t.locale = ?1";

/** ?1 the workout ids as JSON, ?2 the locale. */
const EXERCISE_SELECT =
  "SELECT re.id, re.workout_id, re.exercise_id, re.position, re.sets, re.reps, re.rest_seconds," +
  " re.duration_s, e.name AS exercise_name, e.name_de AS exercise_name_de," +
  displayNameColumn(2) +
  ", e.measure AS exercise_measure, e.equipment AS exercise_equipment" +
  " FROM ready_workout_exercises re JOIN exercises e ON e.id = re.exercise_id" +
  displayNameJoin(2) +
  " WHERE re.workout_id IN (SELECT value FROM json_each(?1)) ORDER BY re.position";

async function exercisesOf(
  db: Readonly<D1Database>,
  ids: readonly string[],
  locale: Locale,
): Promise<Map<string, ReadyWorkoutExercise[]>> {
  const result = await db.prepare(EXERCISE_SELECT).bind(JSON.stringify(ids), locale).all();
  const byWorkout = new Map<string, ReadyWorkoutExercise[]>();

  for (const raw of result.results) {
    const { workout_id: workoutId, ...exercise } = readyWorkoutExerciseRowSchema.parse(raw);
    const list = byWorkout.get(workoutId) ?? [];

    list.push(exercise);
    byWorkout.set(workoutId, list);
  }

  return byWorkout;
}

async function readyWorkoutsWhere(
  db: Readonly<D1Database>,
  where: string,
  values: readonly string[],
  locale: Locale,
): Promise<ReadyWorkout[]> {
  const result = await db
    .prepare(WORKOUT_SELECT + where + " ORDER BY w.position, w.id")
    .bind(locale, ...values)
    .all();

  const rows: z.infer<typeof readyWorkoutRowSchema>[] = [];
  const ids: string[] = [];

  for (const raw of result.results) {
    const row = readyWorkoutRowSchema.parse(raw);

    rows.push(row);
    ids.push(row.id);
  }

  if (rows.length === 0) return [];

  const byWorkout = await exercisesOf(db, ids, locale);

  const workouts: ReadyWorkout[] = [];

  for (const row of rows) {
    const list = byWorkout.get(row.id) ?? [];
    const needs: ReadyWorkoutExercise["exercise_equipment"][] = [];

    for (const exercise of list) needs.push(exercise.exercise_equipment);

    workouts.push(
      Object.assign(row, {
        requires: requiredEquipment(needs),
        estimated_minutes: estimatedMinutes(list),
        exercises: list,
      }),
    );
  }

  return workouts;
}

export function listReadyWorkouts(
  db: Readonly<D1Database>,
  locale: Locale,
): Promise<ReadyWorkout[]> {
  return readyWorkoutsWhere(db, "", [], locale);
}

export async function findReadyWorkout(
  db: Readonly<D1Database>,
  id: string,
  locale: Locale,
): Promise<ReadyWorkout | undefined> {
  const [workout] = await readyWorkoutsWhere(db, " WHERE w.id = ?2", [id], locale);

  return workout;
}
