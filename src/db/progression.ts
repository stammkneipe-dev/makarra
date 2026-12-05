import type { Locale } from "../domain/locale";
import type { WindowSet } from "../domain/progression-overview";
import { windowSetRowSchema } from "../stats-schemas";
import type { DateString } from "../types";
import { displayNameColumn, displayNameJoin } from "./exercise-display";
import { WORK_SET_SQL } from "./work-sets";

/** Every strength work set of the user's strength sessions with from <= performed_on <= to, in one query. */
export async function strengthSetsInWindow(
  db: Readonly<D1Database>,
  userId: string,
  from: DateString,
  to: DateString,
  locale: Locale,
): Promise<WindowSet[]> {
  const result = await db
    .prepare(
      "SELECT sd.id AS session_id, sd.performed_on, sd.created_at, s.set_number, s.reps, s.weight_kg," +
        " s.duration_s, e.id AS exercise_id, e.name AS exercise_name, e.name_de AS exercise_name_de," +
        displayNameColumn(4) +
        ", e.muscle_group" +
        " FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
        " JOIN sessions_data sd ON sd.id = se.session_id" +
        " JOIN exercises e ON e.id = se.exercise_id" +
        displayNameJoin(4) +
        " WHERE sd.user_id = ?1 AND sd.type = 'strength' AND e.kind = 'strength' AND " +
        WORK_SET_SQL +
        " AND sd.performed_on BETWEEN ?2 AND ?3" +
        " ORDER BY sd.performed_on, s.set_number",
    )
    .bind(userId, from, to, locale)
    .all();

  const sets: WindowSet[] = [];

  for (const raw of result.results) sets.push(windowSetRowSchema.parse(raw));

  return sets;
}
