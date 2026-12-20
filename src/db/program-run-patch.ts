import { addDays } from "../domain/dates";
import type { Locale } from "../domain/locale";
import { plannedExercises, nextNumber, sessionsTotal, workoutTitle } from "../domain/programs";
import type { Weekday } from "../types";
import { insertPlan } from "./plans";
import { scheduleRun } from "./program-schedule";
import { endRun } from "./program-end";
import { loadRun, openPlans, PLAN_NOTES } from "./program-runs";

export type RunChanges = {
  readonly weekdays?: readonly Weekday[] | undefined;
  readonly progressive?: boolean | undefined;
  readonly ended: boolean;
  readonly dismissed: boolean;
  readonly weights: readonly { readonly exercise_id: string; readonly weight_kg: number | null }[];
};

export type RunClock = {
  readonly userId: string;
  readonly today: string;
  readonly nowIso: string;
  readonly locale: Locale;
};

function weekdayStatements(
  db: Readonly<D1Database>,
  runId: string,
  weekdays: readonly Weekday[],
  tomorrow: string,
): D1PreparedStatement[] {
  return [
    db
      .prepare("UPDATE program_runs SET weekdays = ?2 WHERE id = ?1")
      .bind(runId, JSON.stringify(weekdays)),
    db
      .prepare(
        "DELETE FROM plans WHERE program_run_id = ?1 AND status = 'planned' AND planned_on >= ?2" +
          " AND started_at IS NULL AND edited_at IS NULL",
      )
      .bind(runId, tomorrow),
    db
      .prepare(
        "DELETE FROM program_run_days WHERE run_id = ?1 AND planned_on >= ?2 AND (plan_id IS NULL" +
          " OR plan_id NOT IN (SELECT id FROM plans WHERE started_at IS NOT NULL OR edited_at IS NOT NULL))",
      )
      .bind(runId, tomorrow),
  ];
}

/**
 * Applies a run patch in one batch, then re-plans. New weekdays drop the open plans from tomorrow
 * on, so today's plan stays. Weights set the current target, and an empty start weight too.
 */
export async function patchRun(
  db: Readonly<D1Database>,
  runId: string,
  changes: Readonly<RunChanges>,
  clock: Readonly<RunClock>,
): Promise<void> {
  const statements: D1PreparedStatement[] = [
    db.prepare("UPDATE program_runs SET updated_at = ?2 WHERE id = ?1").bind(runId, clock.nowIso),
  ];

  if (changes.weekdays !== undefined)
    statements.push(...weekdayStatements(db, runId, changes.weekdays, addDays(clock.today, 1)));

  if (changes.progressive !== undefined)
    statements.push(
      db
        .prepare("UPDATE program_runs SET progressive = ?2 WHERE id = ?1")
        .bind(runId, changes.progressive ? 1 : 0),
    );

  if (changes.dismissed)
    statements.push(
      db
        .prepare("UPDATE program_runs SET dismissed_at = ?2 WHERE id = ?1 AND dismissed_at IS NULL")
        .bind(runId, clock.nowIso),
    );

  for (const weight of changes.weights)
    statements.push(
      db
        .prepare(
          "UPDATE program_run_exercises SET weight_kg = ?3, start_weight_kg = COALESCE(start_weight_kg, ?3)" +
            " WHERE run_id = ?1 AND exercise_id = ?2 AND duration_s IS NULL",
        )
        .bind(runId, weight.exercise_id, weight.weight_kg),
    );

  await db.batch(statements);

  if (changes.ended) await endRun(db, runId, clock.today, clock.nowIso);
  else await scheduleRun(db, clock.userId, runId, clock.today, clock.nowIso, clock.locale);
}

export type NextPlan =
  | { readonly kind: "open" | "created"; readonly planId: string }
  | { readonly kind: "inactive" };

/**
 * The plan of the next session on a day: the run's open plan that day if there is one, else a new
 * one that re-planning numbers in. It is not a generator slot, so it has no client_request_id.
 */
export async function nextPlan(
  db: Readonly<D1Database>,
  runId: string,
  plannedOn: string,
  clock: Readonly<RunClock>,
): Promise<NextPlan> {
  const loaded = await loadRun(db, runId, clock.userId, clock.locale);

  if (loaded === undefined) return { kind: "inactive" };

  const { run } = loaded;
  const number = nextNumber(run.sessions_done, run.status, sessionsTotal(run));

  if (number === null) return { kind: "inactive" };

  const open = (await openPlans(db, runId, plannedOn)).find(
    (plan) => plan.planned_on === plannedOn,
  );

  if (open !== undefined) return { kind: "open", planId: open.id };

  const planId = crypto.randomUUID();

  await insertPlan(db, {
    id: planId,
    userId: clock.userId,
    clientRequestId: null,
    plannedOn,
    title: workoutTitle(run, number),
    notes: PLAN_NOTES,
    exercises: plannedExercises(run, loaded.exercises, number),
    nowIso: clock.nowIso,
    programRunId: runId,
    programSession: number,
  });
  await scheduleRun(db, clock.userId, runId, clock.today, clock.nowIso, clock.locale);

  return { kind: "created", planId };
}
