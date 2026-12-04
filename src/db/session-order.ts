export type OrderedEntry = Readonly<{ id: string; superset: number | null }>;

/**
 * Positions from 1 in array order and the given superset numbers, in one batch. The positions
 * first move past every stored one, so UNIQUE (session_id, position) holds after each statement.
 */
export function reorderStatements(
  db: Readonly<D1Database>,
  sessionId: string,
  entries: readonly OrderedEntry[],
): D1PreparedStatement[] {
  const shift = db
    .prepare(
      "UPDATE session_exercises SET position = position + (SELECT MAX(position) FROM session_exercises" +
        " WHERE session_id = ?1) WHERE session_id = ?1",
    )
    .bind(sessionId);

  return [
    shift,
    ...entries.map((entry, index) =>
      db
        .prepare(
          "UPDATE session_exercises SET position = ?3, superset = ?4 WHERE id = ?1 AND session_id = ?2",
        )
        .bind(entry.id, sessionId, index + 1, entry.superset),
    ),
  ];
}
