// The program reads in the request's language (ADR-019); kept apart so programs.ts stays under 300 lines.

/**
 * display_* come from the translation of ?locale (ADR-019, migration 0023), else the stored text:
 * German for built-in programs, the user's own for theirs (which have no translation rows).
 */
export const PROGRAM_SELECT =
  "SELECT p.id, p.user_id, p.client_request_id, p.title, p.description," +
  " coalesce(t.title, p.title) AS display_title," +
  " CASE WHEN t.program_id IS NULL THEN p.description ELSE coalesce(t.description, p.description) END" +
  " AS display_description, p.experience, p.equipment, p.sessions_per_week, p.weeks, p.deload_week," +
  " p.deload_load_percent, p.next_program_id, p.created_at, p.updated_at FROM programs p" +
  " LEFT JOIN program_translations t ON t.program_id = p.id AND t.locale = ?1";

/** ?1 the program ids as JSON, ?2 the locale. */
export const WORKOUT_SELECT =
  "SELECT w.id, w.program_id, w.position, w.title, coalesce(t.title, w.title) AS display_title" +
  " FROM program_workouts w" +
  " LEFT JOIN program_workout_translations t ON t.workout_id = w.id AND t.locale = ?2" +
  " WHERE w.program_id IN (SELECT value FROM json_each(?1)) ORDER BY w.position";
