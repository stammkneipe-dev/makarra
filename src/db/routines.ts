import type { Locale } from "../domain/locale";
import type { LastWeight, Routine, RoutinePlan } from "../domain/routines";
import { ROUTINE_HORIZON_DAYS, routinePlans } from "../domain/routines";
import { addDays } from "../domain/dates";
import {
  lastWeightRowSchema,
  routineRunRowSchema,
  routineUserRowSchema,
} from "../template-schemas";
import type { DateString } from "../types";
import { planStatements } from "./plans";
import { WORK_SET_SQL } from "./work-sets";
import { templatesWhere } from "./templates";

const ACTIVE_ROUTINE = "paused = 0 AND weekdays <> '[]'";

/** Every user with at least one active routine. */
export async function routineUserIds(db: Readonly<D1Database>): Promise<string[]> {
  const result = await db
    .prepare("SELECT DISTINCT user_id FROM templates WHERE " + ACTIVE_ROUTINE + " ORDER BY user_id")
    .all();

  const ids: string[] = [];

  for (const raw of result.results) ids.push(routineUserRowSchema.parse(raw).user_id);

  return ids;
}

function activeRoutines(
  db: Readonly<D1Database>,
  userId: string,
  locale: Locale,
): Promise<Routine[]> {
  return templatesWhere(db, "user_id = ?1 AND " + ACTIVE_ROUTINE, [userId], locale);
}

/** The days in [from, to] each routine has already handled, by template id. */
async function handledDays(
  db: Readonly<D1Database>,
  templateIds: readonly string[],
  from: DateString,
  to: DateString,
): Promise<Map<string, DateString[]>> {
  const result = await db
    .prepare(
      "SELECT template_id, planned_on FROM routine_runs" +
        " WHERE template_id IN (SELECT value FROM json_each(?1)) AND planned_on BETWEEN ?2 AND ?3",
    )
    .bind(JSON.stringify(templateIds), from, to)
    .all();

  const days = new Map<string, DateString[]>();

  for (const raw of result.results) {
    const row = routineRunRowSchema.parse(raw);
    const list = days.get(row.template_id) ?? [];

    list.push(row.planned_on);
    days.set(row.template_id, list);
  }

  return days;
}

/**
 * Per strength exercise, the heaviest work set weight of the latest session that has work sets of it; cardio
 * exercises never get a weight. Same
 * session order as the progression read models: performed_on, then created_at, then id.
 */
export async function lastSessionWeights(
  db: Readonly<D1Database>,
  userId: string,
  exerciseIds: readonly string[],
): Promise<LastWeight[]> {
  const result = await db
    .prepare(
      "WITH ranked AS (SELECT se.exercise_id, sd.id AS session_id, ROW_NUMBER() OVER (" +
        "PARTITION BY se.exercise_id ORDER BY sd.performed_on DESC, sd.created_at DESC, sd.id DESC) AS rn" +
        " FROM session_exercises se JOIN sessions_data sd ON sd.id = se.session_id" +
        " JOIN exercises e ON e.id = se.exercise_id" +
        " WHERE sd.user_id = ?1 AND sd.type = 'strength' AND e.kind = 'strength'" +
        " AND se.exercise_id IN (SELECT value FROM json_each(?2))" +
        " AND EXISTS (SELECT 1 FROM sets s WHERE s.session_exercise_id = se.id AND " +
        WORK_SET_SQL +
        "))" +
        " SELECT r.exercise_id, MAX(s.weight_kg) AS weight_kg FROM ranked r" +
        " JOIN session_exercises se ON se.session_id = r.session_id AND se.exercise_id = r.exercise_id" +
        " JOIN sets s ON s.session_exercise_id = se.id WHERE r.rn = 1 AND " +
        WORK_SET_SQL +
        " GROUP BY r.exercise_id",
    )
    .bind(userId, JSON.stringify(exerciseIds))
    .all();

  const weights: LastWeight[] = [];

  for (const raw of result.results) weights.push(lastWeightRowSchema.parse(raw));

  return weights;
}

export function routineRequestId(templateId: string, plannedOn: DateString): string {
  return "routine:" + templateId + ":" + plannedOn;
}

/** The plan and its routine_runs row in one batch, so a day is marked handled exactly when it has a plan. */
async function insertRoutinePlan(
  db: Readonly<D1Database>,
  userId: string,
  plan: Readonly<RoutinePlan>,
  nowIso: string,
): Promise<void> {
  const planId = crypto.randomUUID();

  const statements = planStatements(db, {
    id: planId,
    userId,
    clientRequestId: routineRequestId(plan.templateId, plan.plannedOn),
    plannedOn: plan.plannedOn,
    title: plan.title,
    notes: "Routine",
    exercises: plan.exercises,
    nowIso,
  });

  await db.batch([
    ...statements,
    db
      .prepare("INSERT INTO routine_runs (template_id, planned_on, plan_id) VALUES (?1, ?2, ?3)")
      .bind(plan.templateId, plan.plannedOn, planId),
  ]);
}

/**
 * Creates the plans the user's active routines owe for today and the next six days. A concurrent
 * run that handled the same day first makes the batch fail on the routine_runs key; that day is done.
 */
export async function generateRoutinePlans(
  db: Readonly<D1Database>,
  userId: string,
  today: DateString,
  nowIso: string,
  locale: Locale,
): Promise<RoutinePlan[]> {
  const routines = await activeRoutines(db, userId, locale);

  if (routines.length === 0) return [];

  const exerciseIds = [...new Set(routines.flatMap((r) => r.exercises.map((e) => e.exercise_id)))];

  const [days, weights] = await Promise.all([
    handledDays(
      db,
      routines.map((routine) => routine.id),
      today,
      addDays(today, ROUTINE_HORIZON_DAYS - 1),
    ),
    lastSessionWeights(db, userId, exerciseIds),
  ]);

  const plans = routines.flatMap((routine) =>
    routinePlans(today, routine, days.get(routine.id) ?? [], weights),
  );

  const created: RoutinePlan[] = [];

  for (const plan of plans) {
    // oxlint-disable-next-line no-await-in-loop -- one batch per day keeps a failed day from rolling back the others.
    if (await insertedOrRaced(db, userId, plan, nowIso)) created.push(plan);
  }

  return created;
}

async function insertedOrRaced(
  db: Readonly<D1Database>,
  userId: string,
  plan: Readonly<RoutinePlan>,
  nowIso: string,
): Promise<boolean> {
  try {
    await insertRoutinePlan(db, userId, plan, nowIso);

    return true;
  } catch (error) {
    const handled = await db
      .prepare("SELECT 1 AS done FROM routine_runs WHERE template_id = ?1 AND planned_on = ?2")
      .bind(plan.templateId, plan.plannedOn)
      .first();

    if (handled === null) throw error;

    return false;
  }
}
