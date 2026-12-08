import { localizeExercise } from "../domain/exercise-locale";
import type { ExerciseName } from "../domain/own-exercise";
import { exerciseNameRowSchema, exerciseRowSchema } from "../exercise-schemas";
import type { Exercise, LocalizedExercise } from "../types";

const EXERCISE_SELECT =
  "SELECT id, user_id, name, muscle_group, kind, video_url, name_de, instructions," +
  " instructions_de, image_count, created_at, muscles, equipment, notes, archived_at, measure" +
  " FROM exercises";

/** active leaves out the user's archived exercises; all keeps them. */
export type ExerciseScope = "active" | "all";

/** Global catalog rows (user_id IS NULL) plus the user's own, ordered by name. */
export async function listExercises(
  db: Readonly<D1Database>,
  userId: string,
  scope: ExerciseScope,
): Promise<Exercise[]> {
  const archived = scope === "active" ? " AND archived_at IS NULL" : "";

  const result = await db
    .prepare(
      EXERCISE_SELECT +
        " WHERE (user_id IS NULL OR user_id = ?1)" +
        archived +
        " ORDER BY name, id",
    )
    .bind(userId)
    .all();

  const exercises: Exercise[] = [];

  for (const raw of result.results) exercises.push(exerciseRowSchema.parse(raw));

  return exercises;
}

/**
 * Only the user's custom exercises, archived included, ordered by name. Own exercises have no
 * translations, so display_name is their own name (ADR-019).
 */
export async function ownExercises(
  db: Readonly<D1Database>,
  userId: string,
): Promise<LocalizedExercise[]> {
  const result = await db
    .prepare(EXERCISE_SELECT + " WHERE user_id = ?1 ORDER BY name, id")
    .bind(userId)
    .all();

  const exercises: Exercise[] = [];

  for (const raw of result.results) exercises.push(exerciseRowSchema.parse(raw));

  return exercises.map((exercise: Readonly<Exercise>) => localizeExercise(exercise, "en"));
}

/** Names of the catalog and the user's own exercises, archived included, for the duplicate check. */
export async function exerciseNames(
  db: Readonly<D1Database>,
  userId: string,
): Promise<ExerciseName[]> {
  const result = await db
    .prepare(
      "SELECT id, user_id, name, name_de FROM exercises WHERE user_id IS NULL OR user_id = ?1",
    )
    .bind(userId)
    .all();

  const names: ExerciseName[] = [];

  for (const raw of result.results) names.push(exerciseNameRowSchema.parse(raw));

  return names;
}

/** Finds a global or own exercise, archived too; another user's custom exercise reads as missing. */
export async function findExercise(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<Exercise | undefined> {
  const raw = await db
    .prepare(EXERCISE_SELECT + " WHERE id = ?1 AND (user_id IS NULL OR user_id = ?2)")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : exerciseRowSchema.parse(raw);
}

/** Returns false when the id is already taken, by any user or the catalog. */
export async function insertExercise(
  db: Readonly<D1Database>,
  exercise: Readonly<Exercise>,
): Promise<boolean> {
  const result = await db
    .prepare(
      "INSERT INTO exercises (id, user_id, name, muscle_group, kind, video_url, created_at," +
        " muscles, equipment, notes, archived_at, measure)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12) ON CONFLICT (id) DO NOTHING",
    )
    .bind(
      exercise.id,
      exercise.user_id,
      exercise.name,
      exercise.muscle_group,
      exercise.kind,
      exercise.video_url,
      exercise.created_at,
      JSON.stringify(exercise.muscles),
      exercise.equipment,
      exercise.notes,
      exercise.archived_at,
      exercise.measure,
    )
    .run();

  return result.meta.changes === 1;
}

export async function updateExercise(
  db: Readonly<D1Database>,
  exercise: Readonly<Exercise>,
  userId: string,
): Promise<void> {
  await db
    .prepare(
      "UPDATE exercises SET name = ?3, muscle_group = ?4, video_url = ?5, muscles = ?6," +
        " equipment = ?7, notes = ?8, archived_at = ?9, measure = ?10 WHERE id = ?1 AND user_id = ?2",
    )
    .bind(
      exercise.id,
      userId,
      exercise.name,
      exercise.muscle_group,
      exercise.video_url,
      JSON.stringify(exercise.muscles),
      exercise.equipment,
      exercise.notes,
      exercise.archived_at,
      exercise.measure,
    )
    .run();
}

export async function exerciseInUse(db: Readonly<D1Database>, id: string): Promise<boolean> {
  const raw = await db
    .prepare("SELECT 1 AS used FROM session_exercises WHERE exercise_id = ?1 LIMIT 1")
    .bind(id)
    .first();

  return raw !== null;
}

/** Every table whose exercise_id references exercises(id) without ON DELETE CASCADE. */
const EXERCISE_REFERENCES = [
  "session_exercises",
  "plan_exercises",
  "template_exercises",
  "program_exercises",
  "program_run_exercises",
] as const;

const UNREFERENCED = EXERCISE_REFERENCES.map(
  (table) => " AND NOT EXISTS (SELECT 1 FROM " + table + " WHERE exercise_id = ?1)",
).join("");

/**
 * Deletes in one statement only while nothing references the row, so an entry attached after a
 * caller's in-use check keeps the exercise instead of failing the foreign key. kept also covers a
 * row that is gone or not the user's.
 */
export async function deleteExercise(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<"deleted" | "kept"> {
  const result = await db
    .prepare("DELETE FROM exercises WHERE id = ?1 AND user_id = ?2" + UNREFERENCED)
    .bind(id, userId)
    .run();

  return result.meta.changes > 0 ? "deleted" : "kept";
}
