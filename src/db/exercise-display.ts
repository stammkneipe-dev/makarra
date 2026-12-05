// exercise_display_name of the entries in sessions, plans, templates, programs and runs (ADR-019).

/**
 * The exercise's name in the locale bound to ?param, from the same join as the entry: own
 * exercises keep their name, German shows name_de, other languages their translation, else name.
 * Needs `exercises e` in the query and DISPLAY_JOIN after it.
 */
export function displayNameColumn(param: number): string {
  return (
    " CASE WHEN e.user_id IS NOT NULL THEN e.name WHEN ?" +
    String(param) +
    " = 'de' THEN coalesce(e.name_de, e.name) ELSE coalesce(xt.name, e.name) END AS exercise_display_name"
  );
}

/** The translation row of exercises e in the locale bound to ?param; English has none. */
export function displayNameJoin(param: number): string {
  return (
    " LEFT JOIN exercise_translations xt ON xt.exercise_id = e.id AND xt.locale = ?" + String(param)
  );
}
