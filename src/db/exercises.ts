import { exerciseRowSchema } from "../schemas";
import type { Exercise } from "../types";

const EXERCISE_SELECT =
  "SELECT id, user_id, name, muscle_group, kind, video_url, name_de, instructions," +
  " instructions_de, image_count, created_at, muscles FROM exercises";

/** Global catalog rows (user_id IS NULL) plus the user's own, ordered by name. */
export async function listExercises(db: Readonly<D1Database>, userId: string): Promise<Exercise[]> {
  const result = await db
    .prepare(EXERCISE_SELECT + " WHERE user_id IS NULL OR user_id = ?1 ORDER BY name, id")
    .bind(userId)
    .all();

  const exercises: Exercise[] = [];

  for (const raw of result.results) exercises.push(exerciseRowSchema.parse(raw));

  return exercises;
}

/** Only the user's custom exercises, ordered by name. */
export async function ownExercises(db: Readonly<D1Database>, userId: string): Promise<Exercise[]> {
  const result = await db
    .prepare(EXERCISE_SELECT + " WHERE user_id = ?1 ORDER BY name, id")
    .bind(userId)
    .all();

  const exercises: Exercise[] = [];

  for (const raw of result.results) exercises.push(exerciseRowSchema.parse(raw));

  return exercises;
}

/** Finds a global or own exercise; another user's custom exercise reads as missing. */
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
      "INSERT INTO exercises (id, user_id, name, muscle_group, kind, video_url, created_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) ON CONFLICT (id) DO NOTHING",
    )
    .bind(
      exercise.id,
      exercise.user_id,
      exercise.name,
      exercise.muscle_group,
      exercise.kind,
      exercise.video_url,
      exercise.created_at,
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
      "UPDATE exercises SET name = ?3, muscle_group = ?4, video_url = ?5" +
        " WHERE id = ?1 AND user_id = ?2",
    )
    .bind(exercise.id, userId, exercise.name, exercise.muscle_group, exercise.video_url)
    .run();
}

export async function exerciseInUse(db: Readonly<D1Database>, id: string): Promise<boolean> {
  const raw = await db
    .prepare("SELECT 1 AS used FROM session_exercises WHERE exercise_id = ?1 LIMIT 1")
    .bind(id)
    .first();

  return raw !== null;
}

export async function deleteExercise(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db.prepare("DELETE FROM exercises WHERE id = ?1 AND user_id = ?2").bind(id, userId).run();
}
