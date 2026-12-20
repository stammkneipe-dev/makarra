import { exerciseStatements, type NewPlan } from "./plans";

export async function replaceExercises(
  db: Readonly<D1Database>,
  id: string,
  revision: string,
  plan: Readonly<NewPlan>,
): Promise<boolean> {
  // The NOT NULL constraint rolls back the entire batch if the revision changed.
  const update = db
    .prepare(`UPDATE plans SET title = CASE WHEN user_id=? AND updated_at=? AND status='planned' AND program_run_id IS NULL THEN ? ELSE NULL END,
    planned_on=?, updated_at=? WHERE id=?`)
    .bind(plan.userId, revision, plan.title, plan.plannedOn, plan.nowIso, id);

  const remove = db.prepare("DELETE FROM plan_exercises WHERE plan_id=?").bind(id);

  try {
    await db.batch([update, remove, ...exerciseStatements(db, id, plan.exercises)]);

    return true;
  } catch {
    return false;
  }
}
