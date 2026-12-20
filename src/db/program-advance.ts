import type { Locale } from "../domain/locale";
import type { LoggedExercise } from "../domain/programs";
import { advanceRun } from "../domain/programs";
import { scheduleRun } from "./program-schedule";
import { dropOpenPlansStatement } from "./program-end";
import { exerciseStateStatements, loadRun } from "./program-runs";
import { findSession } from "./sessions";

/** A plan change the program hooks care about. */
export type PlanEvent = {
  readonly userId: string;
  readonly planId: string;
  readonly runId: string;
  readonly status: "planned" | "done" | "skipped" | "deleted";
  readonly sessionId: string | null;
  /** Exercises this workout swapped out (issue #276): their progression stays where it is. */
  readonly swapped: readonly string[];
  readonly today: string;
  readonly nowIso: string;
  readonly locale: Locale;
};

async function loggedOf(
  db: Readonly<D1Database>,
  sessionId: string | null,
  userId: string,
  locale: Locale,
): Promise<{ readonly logged: readonly LoggedExercise[]; readonly performedOn: string | null }> {
  const session = sessionId === null ? undefined : await findSession(db, sessionId, userId, locale);

  if (session?.type !== "strength") return { logged: [], performedOn: null };

  return { logged: session.exercises, performedOn: session.performed_on };
}

async function counted(db: Readonly<D1Database>, planId: string): Promise<boolean> {
  const raw = await db
    .prepare("SELECT 1 AS done FROM program_run_sessions WHERE plan_id = ?1")
    .bind(planId)
    .first();

  return raw !== null;
}

/**
 * Counts a done plan as session sessions_done + 1: progression, the session row, the counter, and
 * on the last session the completion, all in one batch. The unique plan_id of program_run_sessions
 * makes a retried PATCH, or a race with one, count once.
 */
async function countPlan(db: Readonly<D1Database>, event: Readonly<PlanEvent>): Promise<void> {
  const loaded = await loadRun(db, event.runId, event.userId, event.locale);

  if (loaded?.run.status !== "active" || (await counted(db, event.planId))) return;

  const { run } = loaded;
  const { logged, performedOn } = await loggedOf(db, event.sessionId, event.userId, event.locale);
  const advance = advanceRun(run, loaded.exercises, logged, event.swapped);
  const day = performedOn ?? event.today;

  const finish = advance.completed ? [dropOpenPlansStatement(db, run.id, "0000-00-00")] : [];

  try {
    await db.batch([
      db
        .prepare(
          "INSERT INTO program_run_sessions (run_id, number, plan_id, session_id, performed_on," +
            " volume_kg) VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
        )
        .bind(run.id, advance.sessions_done, event.planId, event.sessionId, day, advance.volume_kg),
      db
        .prepare(
          "UPDATE program_runs SET sessions_done = ?2, status = ?3, finished_on = ?4, updated_at = ?5" +
            " WHERE id = ?1",
        )
        .bind(
          run.id,
          advance.sessions_done,
          advance.completed ? "completed" : "active",
          advance.completed ? day : null,
          event.nowIso,
        ),
      ...exerciseStateStatements(db, run.id, advance.exercises),
      ...finish,
    ]);
  } catch (error) {
    const raced = await counted(db, event.planId);

    if (!raced) throw error;
  }
}

/**
 * Runs after a program plan changed: done counts it, and every change re-plans the run's open
 * plans. Failures in re-planning are logged; the cron or the next change catches up.
 */
export async function planChanged(
  db: Readonly<D1Database>,
  event: Readonly<PlanEvent>,
): Promise<void> {
  if (event.status === "done") await countPlan(db, event);

  try {
    await scheduleRun(db, event.userId, event.runId, event.today, event.nowIso, event.locale);
  } catch (error) {
    console.error("program re-planning failed", event.runId, error);
  }
}
