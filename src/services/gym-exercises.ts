// Exercise lists through the active gym's filter (ADR-038), shared by REST and MCP.

import { localizedExercises, summarizedExercises } from "../db/exercise-translations";
import type { ExerciseScope } from "../db/exercises";
import { listExerciseRows, listExercises } from "../db/exercises";
import type { NeedsSource } from "../domain/exercise-needs";
import type { GymFilter } from "../domain/gyms";
import { gymHas, gymShows, gymVisible, NO_GYM_FILTER } from "../domain/gyms";
import type { Locale } from "../domain/locale";
import type { Exercise, ExerciseEquipment, ExerciseListRow } from "../exercise-types";
import { activeGymFilter } from "./gyms";

export type GymScope = "all" | "active";

/** Catalog and own exercises; with scope active only what the active gym shows (ADR-038). */
export async function gymExercises(
  db: Readonly<D1Database>,
  userId: string,
  scope: ExerciseScope,
  gym: GymScope,
): Promise<Exercise[]> {
  const exercises = await listExercises(db, userId, scope);

  return gym === "active" ? gymVisible(exercises, await activeGymFilter(db, userId)) : exercises;
}

/** gymExercises without the steps (#127). */
export async function gymExerciseRows(
  db: Readonly<D1Database>,
  userId: string,
  scope: ExerciseScope,
  gym: GymScope,
): Promise<ExerciseListRow[]> {
  const rows = await listExerciseRows(db, userId, scope);

  return gym === "active" ? gymVisible(rows, await activeGymFilter(db, userId)) : rows;
}

/** The active gym's test for one exercise; with scope all it shows everything. */
export async function gymPredicate(
  db: Readonly<D1Database>,
  userId: string,
  gym: GymScope,
): Promise<(exercise: Readonly<NeedsSource>) => boolean> {
  const filter = gym === "active" ? await activeGymFilter(db, userId) : NO_GYM_FILTER;

  return (exercise) => gymShows(exercise, filter);
}

/** GET /api/exercises: full or summary rows in the request's language. */
export async function exerciseList(
  db: Readonly<D1Database>,
  userId: string,
  query: Readonly<{ scope: ExerciseScope; gym: GymScope; summary: boolean }>,
  locale: Locale,
) {
  if (query.summary)
    return summarizedExercises(
      db,
      await gymExerciseRows(db, userId, query.scope, query.gym),
      locale,
    );

  return localizedExercises(db, await gymExercises(db, userId, query.scope, query.gym), locale);
}

/** The active catalog without the active gym's denied exercises, and the filter that ranks it. */
export async function swapCatalog(
  db: Readonly<D1Database>,
  userId: string,
): Promise<{ readonly catalog: Exercise[]; readonly filter: GymFilter }> {
  const filter = await activeGymFilter(db, userId);
  const catalog = await listExercises(db, userId, "active");

  return {
    catalog: catalog.filter((exercise: Readonly<Exercise>) => !filter.deny.includes(exercise.id)),
    filter,
  };
}

type WorkoutEntry = {
  readonly exercise_id: string;
  readonly exercise_name: string;
  readonly exercise_equipment: ExerciseEquipment | null;
};

/** Ready workouts or programs whose every exercise the active gym can do (ADR-038). */
export async function gymWorkouts<T extends { readonly exercises: readonly WorkoutEntry[] }>(
  db: Readonly<D1Database>,
  userId: string,
  items: readonly T[],
  gym: GymScope,
): Promise<readonly T[]> {
  if (gym === "all") return items;

  const filter = await activeGymFilter(db, userId);

  return items.filter((item) =>
    item.exercises.every((entry) =>
      gymHas(
        {
          id: entry.exercise_id,
          user_id: null,
          name: entry.exercise_name,
          equipment: entry.exercise_equipment,
        },
        filter,
      ),
    ),
  );
}
