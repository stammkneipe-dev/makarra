/**
 * The one definition of a work set for SQL (ADR-009); `s` is the alias of `sets`. Statistics
 * read only strength work sets: `e.kind = 'strength' AND ` + WORK_SET_SQL.
 */
export const WORK_SET_SQL = "s.warmup = 0";

/**
 * Week goal: a session counts unless it has sets and every one is a warm-up. Cardio sets are
 * work sets, so a rowing-only session still counts; rides and swims always count. Needs `sessions_data` unaliased.
 */
export const COUNTED_SESSION_SQL =
  "(type <> 'strength' OR NOT EXISTS (SELECT 1 FROM sets s JOIN session_exercises se" +
  " ON se.id = s.session_exercise_id WHERE se.session_id = sessions_data.id)" +
  " OR EXISTS (SELECT 1 FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
  " WHERE se.session_id = sessions_data.id AND " +
  WORK_SET_SQL +
  "))";
