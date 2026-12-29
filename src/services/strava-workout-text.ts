import { exercisePrimaryMuscles } from "../db/exercise-muscles";
import { exerciseKinds } from "../db/exercises";
import type { Locale } from "../domain/locale";
import { describeStravaWorkout } from "../domain/strava-description";
import type { DescribedExercise } from "../domain/strava-description";

/** Work-set text for the exercises of one strength session. */
export async function stravaWorkoutText(
  db: Readonly<D1Database>,
  userId: string,
  locale: Locale,
  exercises: readonly Readonly<DescribedExercise>[],
): Promise<string | null> {
  const ids: string[] = [];

  for (const entry of exercises) ids.push(entry.exercise_id);

  return describeStravaWorkout(
    exercises,
    await exerciseKinds(db, userId, ids),
    await exercisePrimaryMuscles(db, userId, ids),
    locale,
  );
}
