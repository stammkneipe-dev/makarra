import type { VolumeSet } from "../domain/muscle-volume";
import { volumeSetRowSchema } from "../stats-schemas";
import type { DateString } from "../types";

// After #67 the warm-up filter goes here: " AND " + WORK_SET_SQL from src/db/work-sets.ts.
const WORK_SETS_ONLY = "";

/** Every set of the user's strength exercises in strength sessions with from <= performed_on <= to. */
export async function volumeSetsInWindow(
  db: Readonly<D1Database>,
  userId: string,
  from: DateString,
  to: DateString,
): Promise<VolumeSet[]> {
  const result = await db
    .prepare(
      "SELECT sd.performed_on, s.reps, s.weight_kg, e.muscles, e.muscle_group" +
        " FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
        " JOIN sessions_data sd ON sd.id = se.session_id" +
        " JOIN exercises e ON e.id = se.exercise_id" +
        " WHERE sd.user_id = ?1 AND sd.type = 'strength' AND e.kind = 'strength'" +
        " AND sd.performed_on BETWEEN ?2 AND ?3" +
        WORK_SETS_ONLY,
    )
    .bind(userId, from, to)
    .all();

  const sets: VolumeSet[] = [];

  for (const raw of result.results) sets.push(volumeSetRowSchema.parse(raw));

  return sets;
}
