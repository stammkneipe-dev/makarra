/** Deletes the run's planned plans; with from, only those on or after that day. Started and edited plans stay (ADR-042). */
export function dropOpenPlansStatement(
  db: Readonly<D1Database>,
  runId: string,
  from: string,
): D1PreparedStatement {
  return db
    .prepare(
      "DELETE FROM plans WHERE program_run_id = ?1 AND status = 'planned' AND planned_on >= ?2" +
        " AND started_at IS NULL AND edited_at IS NULL",
    )
    .bind(runId, from);
}

/** Ends a run: status ended, finished today, its open plans gone; done plans stay. */
export async function endRun(
  db: Readonly<D1Database>,
  runId: string,
  today: string,
  nowIso: string,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        "UPDATE program_runs SET status = 'ended', finished_on = ?2, updated_at = ?3" +
          " WHERE id = ?1 AND status = 'active'",
      )
      .bind(runId, today, nowIso),
    dropOpenPlansStatement(db, runId, "0000-00-00"),
  ]);
}
