import { isoWeekday } from "../domain/dates";
import type { PlanStatus, Weekday } from "../types";
import type { NewTargetSet, TargetSets } from "./target-sets";
import { targetSetStatements } from "./target-sets";

export type NewPlanSet = NewTargetSet;

export type NewPlanExercise = TargetSets & {
  readonly exercise_id: string;
  readonly notes?: string | null | undefined;
  readonly superset?: number | null | undefined;
};

export interface NewPlan {
  readonly author?: string;
  readonly id: string;
  readonly userId: string;
  readonly clientRequestId: string | null;
  readonly plannedOn: string;
  readonly title: string;
  readonly notes: string | null;
  readonly exercises: readonly NewPlanExercise[];
  readonly nowIso: string;
  readonly programRunId?: string | undefined;
  readonly programSession?: number | undefined;
  /** The series slot this plan is generated for; defaults to plannedOn (ADR-042). */
  readonly originOn?: string | undefined;
  readonly originWeekday?: Weekday | undefined;
}

export interface PlanChanges {
  readonly planned_on: string;
  readonly title: string;
  readonly notes: string | null;
  readonly status: PlanStatus;
  readonly session_id: string | null;
}

export function exerciseStatements(
  db: Readonly<D1Database>,
  planId: string,
  exercises: readonly NewPlanExercise[],
): D1PreparedStatement[] {
  return exercises.flatMap((exercise, index) => {
    const exerciseRowId = crypto.randomUUID();

    return [
      db
        .prepare(
          "INSERT INTO plan_exercises (id, plan_id, exercise_id, position, notes, superset)" +
            " VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
        )
        .bind(
          exerciseRowId,
          planId,
          exercise.exercise_id,
          index + 1,
          exercise.notes ?? null,
          exercise.superset ?? null,
        ),
      ...targetSetStatements(
        db,
        { table: "plan_sets", parent: "plan_exercise_id" },
        exerciseRowId,
        exercise,
      ),
    ];
  });
}

/** The statements that insert a plan with its exercises and sets; run them in one batch. */
export function planStatements(
  db: Readonly<D1Database>,
  plan: Readonly<NewPlan>,
): D1PreparedStatement[] {
  const originOn = plan.originOn ?? plan.plannedOn;
  const originWeekday = plan.originWeekday ?? isoWeekday(originOn);

  return [
    db
      .prepare(
        "INSERT INTO plans (id, user_id, client_request_id, planned_on, title, notes, created_at," +
          " updated_at, program_run_id, program_session,created_by_user_id, origin_on, origin_weekday)" +
          " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7, ?8, ?9,?10,?11,?12)",
      )
      .bind(
        plan.id,
        plan.userId,
        plan.clientRequestId,
        plan.plannedOn,
        plan.title,
        plan.notes,
        plan.nowIso,
        plan.programRunId ?? null,
        plan.programSession ?? null,
        plan.author ?? null,
        originOn,
        originWeekday,
      ),
    ...exerciseStatements(db, plan.id, plan.exercises),
  ];
}

/** One batch, so the plan, its exercises, and its sets land together or not at all. */
export async function insertPlan(db: Readonly<D1Database>, plan: Readonly<NewPlan>): Promise<void> {
  await db.batch(planStatements(db, plan));
}

export type PlanUpdateOptions = {
  /** Optimistic concurrency: refuse when the stored updated_at differs (ADR-042). */
  readonly expectedRevision?: string | null;
  /** A started unit may not be moved or have its exercises replaced. */
  readonly protectStarted?: boolean;
};

/**
 * Writes the stored fields of a plan. Returns false when a guard refused (stale revision or a
 * started unit), so the route can answer 409 instead of reporting success.
 */
export async function updatePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  changes: Readonly<PlanChanges>,
  nowIso: string,
  options: Readonly<PlanUpdateOptions> = {},
): Promise<boolean> {
  const result = await db
    .prepare(
      "UPDATE plans SET planned_on = ?3, title = ?4, notes = ?5, status = ?6, session_id = ?7," +
        " updated_at = ?8 WHERE id = ?1 AND user_id = ?2" +
        " AND (?9 IS NULL OR updated_at = ?9) AND (?10 = 0 OR started_at IS NULL)",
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
      options.expectedRevision ?? null,
      options.protectStarted === true ? 1 : 0,
    )
    .run();

  return result.meta.changes > 0;
}

export async function deletePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<boolean> {
  const result = await db
    .prepare("DELETE FROM plans WHERE id = ?1 AND user_id = ?2 AND started_at IS NULL")
    .bind(id, userId)
    .run();

  return result.meta.changes > 0;
}

export { findPlan, findPlanByRequest, listPlans } from "./plan-reads";
