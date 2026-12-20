type Workout = {
  readonly title: string;
  readonly exercise_ids: readonly string[];
  readonly supersets: readonly (number | null)[];
};

export async function appendNote(
  db: Readonly<D1Database>,
  user: string,
  id: string,
  note: string,
  now: string,
): Promise<boolean> {
  const result = await db
    .prepare(`UPDATE sessions_data SET notes=coalesce(notes || char(10),'') || ?,updated_at=?
 WHERE user_id=? AND id=? AND length(coalesce(notes,''))+length(?) < 1000`)
    .bind(note, now, user, id, note)
    .run();

  return result.meta.changes === 1;
}

type Edit = {
  readonly id: string;
  readonly replacement: string;
  readonly sets: number;
  readonly reps: number;
};

export async function editTargets(
  db: Readonly<D1Database>,
  user: string,
  run: string,
  workouts: readonly Workout[],
  edit: Edit,
): Promise<boolean> {
  const next = workouts.map((workout) => ({
    ...workout,
    exercise_ids: workout.exercise_ids.map((id) => (id === edit.id ? edit.replacement : id)),
  }));

  const [result] = await db.batch([
    db
      .prepare(`UPDATE program_run_exercises SET exercise_id=?3, sets=?4, reps=?5,
 weight_kg=CASE WHEN ?2=?3 THEN weight_kg END,start_weight_kg=CASE WHEN ?2=?3 THEN start_weight_kg END,
 last_lifted_kg=CASE WHEN ?2=?3 THEN last_lifted_kg END,fail_streak=CASE WHEN ?2=?3 THEN fail_streak ELSE 0 END
 WHERE run_id=?1 AND exercise_id=?2 AND EXISTS(SELECT 1 FROM program_runs WHERE id=?1 AND user_id=?6 AND status='active' AND workouts=?7)`)
      .bind(run, edit.id, edit.replacement, edit.sets, edit.reps, user, JSON.stringify(workouts)),
    db
      .prepare("UPDATE program_runs SET workouts=? WHERE id=? AND user_id=? AND changes()=1")
      .bind(JSON.stringify(next), run, user),
  ]);

  return result?.meta.changes === 1;
}
