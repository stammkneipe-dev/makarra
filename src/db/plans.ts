import type { z } from "zod";
import type { Locale } from "../domain/locale";
import { planExerciseRowSchema, planRowSchema, planSetRowSchema } from "../plan-schemas";
import { splitSets } from "../domain/warmups";
import type { Plan, PlanExercise, PlanSet, PlanStatus } from "../types";
import type { NewTargetSet, TargetSets } from "./target-sets";
import { targetSetStatements } from "./target-sets";
import { displayNameColumn, displayNameJoin } from "./exercise-display";

type PlanRow = z.infer<typeof planRowSchema>;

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
}

export interface PlanChanges {
  readonly planned_on: string;
  readonly title: string;
  readonly notes: string | null;
  readonly status: PlanStatus;
  readonly session_id: string | null;
}

const PLAN_SELECT =
  "SELECT id, client_request_id, planned_on, title, notes, status, session_id, created_at," +
  " updated_at, program_run_id, program_session, created_by_user_id," +
  " (SELECT display_name FROM profiles WHERE user_id=plans.created_by_user_id) AS created_by_name FROM plans";

function groupPlanSets(rows: readonly unknown[]): Map<string, PlanSet[]> {
  const setsByExercise = new Map<string, PlanSet[]>();

  for (const raw of rows) {
    const row = planSetRowSchema.parse(raw);
    const list = setsByExercise.get(row.plan_exercise_id) ?? [];
    list.push({
      id: row.id,
      set_number: row.set_number,
      reps: row.reps,
      weight_kg: row.weight_kg,
      rest_seconds: row.rest_seconds,
      duration_s: row.duration_s,
      distance_m: row.distance_m,
      level: row.level,
      warmup: row.warmup,
    });
    setsByExercise.set(row.plan_exercise_id, list);
  }

  return setsByExercise;
}

async function loadPlanExercises(
  db: Readonly<D1Database>,
  planIds: readonly string[],
  locale: Locale,
): Promise<Map<string, PlanExercise[]>> {
  const ids = JSON.stringify(planIds);

  const [exerciseResult, setResult] = await Promise.all([
    db
      .prepare(
        "SELECT pe.id, pe.plan_id, pe.exercise_id, pe.position, pe.notes, pe.superset, e.name AS exercise_name, e.name_de AS exercise_name_de," +
          displayNameColumn(2) +
          ", e.measure AS exercise_measure, e.equipment AS exercise_equipment FROM plan_exercises pe JOIN exercises e ON e.id = pe.exercise_id" +
          displayNameJoin(2) +
          " WHERE pe.plan_id IN (SELECT value FROM json_each(?1)) ORDER BY pe.position",
      )
      .bind(ids, locale)
      .all(),
    db
      .prepare(
        "SELECT ps.id, ps.plan_exercise_id, ps.set_number, ps.reps, ps.weight_kg, ps.rest_seconds," +
          " ps.duration_s, ps.distance_m, ps.level, ps.warmup FROM plan_sets ps JOIN plan_exercises pe ON pe.id = ps.plan_exercise_id" +
          " WHERE pe.plan_id IN (SELECT value FROM json_each(?1)) ORDER BY ps.set_number",
      )
      .bind(ids)
      .all(),
  ]);

  const setsByExercise = groupPlanSets(setResult.results);

  const byPlan = new Map<string, PlanExercise[]>();

  for (const raw of exerciseResult.results) {
    const { plan_id: planId, ...row } = planExerciseRowSchema.parse(raw);
    const list = byPlan.get(planId) ?? [];

    list.push({ ...row, ...splitSets(setsByExercise.get(row.id) ?? []) });
    byPlan.set(planId, list);
  }

  return byPlan;
}

async function toPlans(
  db: Readonly<D1Database>,
  rows: readonly Readonly<PlanRow>[],
  locale: Locale,
): Promise<Plan[]> {
  const exercises =
    rows.length === 0
      ? new Map<string, PlanExercise[]>()
      : await loadPlanExercises(
          db,
          rows.map((row) => row.id),
          locale,
        );

  return rows.map(({ created_by_user_id, created_by_name, ...row }) => {
    const plan = { ...row, exercises: exercises.get(row.id) ?? [] };

    return created_by_user_id === null ? plan : { ...plan, created_by_user_id, created_by_name };
  });
}

async function plansWhere(
  db: Readonly<D1Database>,
  where: string,
  values: readonly (string | null)[],
  locale: Locale,
): Promise<Plan[]> {
  const result = await db
    .prepare(PLAN_SELECT + " WHERE " + where + " ORDER BY planned_on, created_at, id")
    .bind(...values)
    .all();

  const rows: PlanRow[] = [];

  for (const raw of result.results) rows.push(planRowSchema.parse(raw));

  return toPlans(db, rows, locale);
}

/** Oldest planned_on first; both bounds are inclusive. */
export function listPlans(
  db: Readonly<D1Database>,
  userId: string,
  from: string | null,
  to: string | null,
  locale: Locale,
  author: string | null = null,
): Promise<Plan[]> {
  return plansWhere(
    db,
    "user_id = ?1 AND (?2 IS NULL OR planned_on >= ?2) AND (?3 IS NULL OR planned_on <= ?3) AND (?4 IS NULL OR created_by_user_id=?4)",
    [userId, from, to, author],
    locale,
  );
}

export async function findPlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale,
): Promise<Plan | undefined> {
  const [plan] = await plansWhere(db, "id = ?2 AND user_id = ?1", [userId, id], locale);

  return plan;
}

export async function findPlanByRequest(
  db: Readonly<D1Database>,
  clientRequestId: string,
  userId: string,
  locale: Locale,
): Promise<Plan | undefined> {
  const [plan] = await plansWhere(
    db,
    "client_request_id = ?2 AND user_id = ?1",
    [userId, clientRequestId],
    locale,
  );

  return plan;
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
  return [
    db
      .prepare(
        "INSERT INTO plans (id, user_id, client_request_id, planned_on, title, notes, created_at," +
          " updated_at, program_run_id, program_session,created_by_user_id) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7, ?8, ?9,?10)",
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
      ),
    ...exerciseStatements(db, plan.id, plan.exercises),
  ];
}

/** One batch, so the plan, its exercises, and its sets land together or not at all. */
export async function insertPlan(db: Readonly<D1Database>, plan: Readonly<NewPlan>): Promise<void> {
  await db.batch(planStatements(db, plan));
}

export async function updatePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  changes: Readonly<PlanChanges>,
  nowIso: string,
): Promise<void> {
  await db
    .prepare(
      "UPDATE plans SET planned_on = ?3, title = ?4, notes = ?5, status = ?6, session_id = ?7," +
        " updated_at = ?8 WHERE id = ?1 AND user_id = ?2",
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
    )
    .run();
}

export async function deletePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db.prepare("DELETE FROM plans WHERE id = ?1 AND user_id = ?2").bind(id, userId).run();
}
