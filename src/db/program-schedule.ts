import type { Locale } from "../domain/locale";
import type { LoadedRun } from "../domain/program-view";
import type { ProgramSchedule } from "../domain/programs";
import { plannedExercises, programSchedule, workoutTitle } from "../domain/programs";
import { addDays } from "../domain/dates";
import { ROUTINE_HORIZON_DAYS } from "../domain/routines";
import { activeRunRowSchema, runDayRowSchema } from "../program-row-schemas";
import { exerciseStatements, planStatements } from "./plans";
import { loadRuns, openPlans, PLAN_NOTES } from "./program-runs";

export function programRequestId(runId: string, plannedOn: string): string {
  return "program:" + runId + ":" + plannedOn;
}

async function handledDays(
  db: Readonly<D1Database>,
  runId: string,
  from: string,
  to: string,
): Promise<string[]> {
  const result = await db
    .prepare(
      "SELECT run_id, planned_on FROM program_run_days WHERE run_id = ?1 AND planned_on BETWEEN ?2 AND ?3",
    )
    .bind(runId, from, to)
    .all();

  const days: string[] = [];

  for (const raw of result.results) days.push(runDayRowSchema.parse(raw).planned_on);

  return days;
}

/** Title, number, and exercises of a plan rewritten in place; its id stays. */
function renumberStatements(
  db: Readonly<D1Database>,
  loaded: Readonly<LoadedRun>,
  planId: string,
  number: number,
  nowIso: string,
): D1PreparedStatement[] {
  const { run } = loaded;

  return [
    db
      .prepare("UPDATE plans SET title = ?2, program_session = ?3, updated_at = ?4 WHERE id = ?1")
      .bind(planId, workoutTitle(run, number), number, nowIso),
    db.prepare("DELETE FROM plan_exercises WHERE plan_id = ?1").bind(planId),
    ...exerciseStatements(db, planId, plannedExercises(run, loaded.exercises, number)),
  ];
}

function createStatements(
  db: Readonly<D1Database>,
  userId: string,
  loaded: Readonly<LoadedRun>,
  slot: ProgramSchedule["create"][number],
  nowIso: string,
): D1PreparedStatement[] {
  const { run } = loaded;
  const planId = crypto.randomUUID();

  return [
    ...planStatements(db, {
      id: planId,
      userId,
      clientRequestId: programRequestId(run.id, slot.planned_on),
      plannedOn: slot.planned_on,
      title: workoutTitle(run, slot.number),
      notes: PLAN_NOTES,
      exercises: plannedExercises(run, loaded.exercises, slot.number),
      nowIso,
      programRunId: run.id,
      programSession: slot.number,
    }),
    db
      .prepare("INSERT INTO program_run_days (run_id, planned_on, plan_id) VALUES (?1, ?2, ?3)")
      .bind(run.id, slot.planned_on, planId),
  ];
}

/**
 * Brings a run's plans in line: open plans from today get the next numbers and current targets,
 * new weekday slots in the 7-day horizon get plans, and plans past the end go. One batch; a
 * concurrent call that handled a day first makes it fail on the program_run_days key, and the
 * retry reads that state and changes nothing twice.
 */
export async function scheduleRun(
  db: Readonly<D1Database>,
  userId: string,
  runId: string,
  today: string,
  nowIso: string,
  locale: Locale,
): Promise<void> {
  try {
    await scheduleOnce(db, userId, runId, today, nowIso, locale);
  } catch {
    await scheduleOnce(db, userId, runId, today, nowIso, locale);
  }
}

async function scheduleOnce(
  db: Readonly<D1Database>,
  userId: string,
  runId: string,
  today: string,
  nowIso: string,
  locale: Locale,
): Promise<void> {
  const [loaded] = await loadRuns(db, "user_id = ?1 AND id = ?2", [userId, runId], locale);

  if (loaded === undefined) return;

  const [handled, open] = await Promise.all([
    handledDays(db, runId, today, addDays(today, ROUTINE_HORIZON_DAYS - 1)),
    openPlans(db, runId, today),
  ]);

  const schedule = programSchedule(today, loaded.run, handled, open);

  const statements = [
    ...schedule.drop.map((id) => db.prepare("DELETE FROM plans WHERE id = ?1").bind(id)),
    ...schedule.renumber.flatMap((entry) =>
      renumberStatements(db, loaded, entry.plan_id, entry.number, nowIso),
    ),
    ...schedule.create.flatMap((slot) => createStatements(db, userId, loaded, slot, nowIso)),
  ];

  if (statements.length > 0) await db.batch(statements);
}

/** Every active run, for the daily cron. */
export async function activeRuns(
  db: Readonly<D1Database>,
): Promise<{ readonly id: string; readonly user_id: string }[]> {
  const result = await db
    .prepare("SELECT id, user_id FROM program_runs WHERE status = 'active' ORDER BY user_id")
    .all();

  const runs: { id: string; user_id: string }[] = [];

  for (const raw of result.results) runs.push(activeRunRowSchema.parse(raw));

  return runs;
}
