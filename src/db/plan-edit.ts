import type { NewPlan, NewPlanExercise, PlanChanges } from "./plans";
import { exerciseStatements } from "./plans";
import { guardStatements } from "./plan-edits";

/**
 * AI edits: replaces a non-program plan against a revision. The NOT NULL constraint on title
 * rolls the batch back when the revision changed. Kept as the legacy contract of
 * services/ai-schedule.ts.
 */
export async function replaceExercises(
  db: Readonly<D1Database>,
  id: string,
  revision: string,
  plan: Readonly<NewPlan>,
): Promise<boolean> {
  const update = db
    .prepare(
      `UPDATE plans SET title = CASE WHEN user_id=? AND updated_at=? AND status='planned' AND program_run_id IS NULL THEN ? ELSE NULL END,
    planned_on=?, updated_at=? WHERE id=?`,
    )
    .bind(plan.userId, revision, plan.title, plan.plannedOn, plan.nowIso, id);

  const remove = db.prepare("DELETE FROM plan_exercises WHERE plan_id=?").bind(id);

  try {
    await db.batch([update, remove, ...exerciseStatements(db, id, plan.exercises)]);

    return true;
  } catch {
    return false;
  }
}

/**
 * A one-off move (ADR-042). The update keeps the origin day handled and marks the target day
 * handled too, so the routine or program generator cannot create a duplicate there. Both handled
 * inserts are conditioned on the update having happened.
 */
export async function movePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  changes: Readonly<PlanChanges>,
  nowIso: string,
  expectedRevision: string | null,
): Promise<boolean> {
  const update = db
    .prepare(
      "UPDATE plans SET planned_on = ?3, title = ?4, notes = ?5, status = ?6, session_id = ?7," +
        " updated_at = ?8, edited_at = ?8 WHERE id = ?1 AND user_id = ?2 AND started_at IS NULL" +
        " AND (?9 IS NULL OR updated_at = ?9)",
    )
    .bind(
      id,
      userId,
      changes.planned_on,
      changes.title,
      changes.notes,
      changes.status,
      changes.session_id,
      nowIso,
      expectedRevision,
    );

  const wrote = "EXISTS (SELECT 1 FROM plans WHERE id = ?1 AND updated_at = ?4)";

  const routine = db
    .prepare(
      "INSERT OR IGNORE INTO routine_runs (template_id, planned_on, plan_id)" +
        " SELECT template_id, ?3, ?1 FROM routine_runs WHERE plan_id = ?1 AND " +
        wrote,
    )
    .bind(id, userId, changes.planned_on, nowIso);

  const program = db
    .prepare(
      "INSERT OR IGNORE INTO program_run_days (run_id, planned_on, plan_id)" +
        " SELECT program_run_id, ?3, ?1 FROM plans WHERE id = ?1 AND program_run_id IS NOT NULL AND " +
        wrote,
    )
    .bind(id, userId, changes.planned_on, nowIso);

  const results = await db.batch([update, routine, program]);

  return (results[0]?.meta.changes ?? 0) > 0;
}

/**
 * Replaces a plan's exercises before start, revision-guarded, in one batch. The guard statement
 * rolls the batch back when the update did not land.
 */
export async function replacePlanExercises(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  changes: Readonly<PlanChanges>,
  exercises: readonly NewPlanExercise[],
  nowIso: string,
  expectedRevision: string | null,
): Promise<boolean> {
  const guard = crypto.randomUUID();

  const update = db
    .prepare(
      "UPDATE plans SET planned_on = ?3, title = ?4, notes = ?5, status = ?6, session_id = ?7," +
        " updated_at = ?8, edited_at = ?8 WHERE id = ?1 AND user_id = ?2 AND status = 'planned'" +
        " AND started_at IS NULL AND (?9 IS NULL OR updated_at = ?9)",
    )
    .bind(
      id,
      userId,
      changes.planned_on,
      changes.title,
      changes.notes,
      changes.status,
      changes.session_id,
      nowIso,
      expectedRevision,
    );

  try {
    await db.batch([
      update,
      db.prepare("DELETE FROM plan_exercises WHERE plan_id = ?1").bind(id),
      ...exerciseStatements(db, id, exercises),
      ...guardStatements(
        db,
        guard,
        "EXISTS (SELECT 1 FROM plans WHERE id = ?2 AND updated_at = ?3 AND edited_at = ?3)",
        [id, nowIso],
      ),
    ]);

    return true;
  } catch {
    return false;
  }
}
