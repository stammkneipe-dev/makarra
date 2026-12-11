import type { z } from "zod";
import type { Locale } from "../domain/locale";
import type { NamedState, RunExerciseState } from "../domain/program-progression";
import type { LoadedRun } from "../domain/program-view";
import { runView } from "../domain/program-view";
import type { OpenPlan } from "../domain/programs";
import {
  openPlanRowSchema,
  runExerciseRowSchema,
  runRowSchema,
  runSessionRowSchema,
} from "../program-row-schemas";
import type { ProgramRun } from "../program-types";
import { displayNameColumn, displayNameJoin } from "./exercise-display";

type RunRow = z.infer<typeof runRowSchema>;

const RUN_SELECT =
  "SELECT id, client_request_id, program_id, title, workouts, sessions_per_week, weeks," +
  " deload_week, deload_load_percent, weekdays, progressive, status, sessions_done, started_on," +
  " finished_on, dismissed_at, created_at, updated_at FROM program_runs";

export const PLAN_NOTES = "Trainingsplan";

async function runExercises(
  db: Readonly<D1Database>,
  runIds: readonly string[],
  locale: Locale,
): Promise<Map<string, NamedState[]>> {
  const result = await db
    .prepare(
      "SELECT re.run_id, re.exercise_id, e.name AS exercise_name, e.name_de AS exercise_name_de," +
        displayNameColumn(2) +
        "," +
        " re.sets, re.reps, re.rest_seconds, re.duration_s, re.distance_m, re.level, re.main," +
        " re.progression, re.warmup_sets, re.start_weight_kg, re.weight_kg, re.last_lifted_kg, re.fail_streak" +
        " FROM program_run_exercises re JOIN exercises e ON e.id = re.exercise_id" +
        displayNameJoin(2) +
        " WHERE re.run_id IN (SELECT value FROM json_each(?1)) ORDER BY re.rowid",
    )
    .bind(JSON.stringify(runIds), locale)
    .all();

  const byRun = new Map<string, NamedState[]>();

  for (const raw of result.results) {
    const { run_id: runId, ...state } = runExerciseRowSchema.parse(raw);
    const list = byRun.get(runId) ?? [];

    list.push(state);
    byRun.set(runId, list);
  }

  return byRun;
}

async function runVolumes(
  db: Readonly<D1Database>,
  runIds: readonly string[],
): Promise<Map<string, number[]>> {
  const result = await db
    .prepare(
      "SELECT run_id, number, volume_kg FROM program_run_sessions" +
        " WHERE run_id IN (SELECT value FROM json_each(?1)) ORDER BY number",
    )
    .bind(JSON.stringify(runIds))
    .all();

  const byRun = new Map<string, number[]>();

  for (const raw of result.results) {
    const row = runSessionRowSchema.parse(raw);
    const list = byRun.get(row.run_id) ?? [];

    list.push(row.volume_kg);
    byRun.set(row.run_id, list);
  }

  return byRun;
}

/** Runs matching the WHERE clause, newest first, with their exercise states and session volumes. */
export async function loadRuns(
  db: Readonly<D1Database>,
  where: string,
  values: readonly string[],
  locale: Locale,
): Promise<LoadedRun[]> {
  const result = await db
    .prepare(RUN_SELECT + " WHERE " + where + " ORDER BY created_at DESC, id DESC")
    .bind(...values)
    .all();

  const rows: RunRow[] = [];

  for (const raw of result.results) rows.push(runRowSchema.parse(raw));

  if (rows.length === 0) return [];

  const ids: string[] = [];

  for (const row of rows) ids.push(row.id);

  const [exercises, volumes] = await Promise.all([
    runExercises(db, ids, locale),
    runVolumes(db, ids),
  ]);

  const loaded: LoadedRun[] = [];

  for (const run of rows)
    loaded.push({
      run,
      exercises: exercises.get(run.id) ?? [],
      volumes: volumes.get(run.id) ?? [],
    });

  return loaded;
}

export async function loadRun(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale,
): Promise<LoadedRun | undefined> {
  const [loaded] = await loadRuns(db, "user_id = ?1 AND id = ?2", [userId, id], locale);

  return loaded;
}

/** The run's planned plans in date order: today and later ones are the ones the generator numbers. */
export async function openPlans(
  db: Readonly<D1Database>,
  runId: string,
  from: string,
): Promise<OpenPlan[]> {
  const result = await db
    .prepare(
      "SELECT id, program_run_id, planned_on, program_session FROM plans WHERE program_run_id = ?1" +
        " AND status = 'planned' AND planned_on >= ?2 ORDER BY planned_on, created_at, id",
    )
    .bind(runId, from)
    .all();

  const plans: OpenPlan[] = [];

  for (const raw of result.results) plans.push(openPlanRowSchema.parse(raw));

  return plans;
}

function isActive(entry: Readonly<{ readonly run: { readonly status: string } }>): boolean {
  return entry.run.status === "active";
}

/** next.plan_id is the open plan from today on that carries the next number. */
async function views(
  db: Readonly<D1Database>,
  loaded: readonly LoadedRun[],
  today: string,
): Promise<ProgramRun[]> {
  const runs: ProgramRun[] = [];

  for (const entry of loaded)
    // oxlint-disable-next-line no-await-in-loop -- one query per run; a user has few runs.
    runs.push(runView(entry, await openPlans(db, entry.run.id, today)));

  return runs;
}

export async function findRun(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  today: string,
  locale: Locale,
): Promise<ProgramRun | undefined> {
  const [run] = await views(
    db,
    await loadRuns(db, "user_id = ?1 AND id = ?2", [userId, id], locale),
    today,
  );

  return run;
}

export async function findRunByRequest(
  db: Readonly<D1Database>,
  clientRequestId: string,
  userId: string,
  today: string,
  locale: Locale,
): Promise<ProgramRun | undefined> {
  const loaded = await loadRuns(
    db,
    "user_id = ?1 AND client_request_id = ?2",
    [userId, clientRequestId],
    locale,
  );

  const [run] = await views(db, loaded, today);

  return run;
}

export async function listRuns(
  db: Readonly<D1Database>,
  userId: string,
  today: string,
  locale: Locale,
): Promise<ProgramRun[]> {
  return views(db, await loadRuns(db, "user_id = ?1", [userId], locale), today);
}

/** The active run, else a completed one the user has not closed yet. */
export async function currentRun(
  db: Readonly<D1Database>,
  userId: string,
  today: string,
  locale: Locale,
): Promise<ProgramRun | undefined> {
  const loaded = await loadRuns(
    db,
    "user_id = ?1 AND (status = 'active' OR (status = 'completed' AND dismissed_at IS NULL))",
    [userId],
    locale,
  );

  const active = loaded.find((entry) => isActive(entry)) ?? loaded[0];
  const [run] = await views(db, active === undefined ? [] : [active], today);

  return run;
}

export async function activeRunId(
  db: Readonly<D1Database>,
  userId: string,
  locale: Locale,
): Promise<string | undefined> {
  const [active] = await loadRuns(db, "user_id = ?1 AND status = 'active'", [userId], locale);

  return active?.run.id;
}

export function exerciseStateStatements(
  db: Readonly<D1Database>,
  runId: string,
  states: readonly RunExerciseState[],
): D1PreparedStatement[] {
  return states.map((state) =>
    db
      .prepare(
        "UPDATE program_run_exercises SET reps = ?3, start_weight_kg = ?4, weight_kg = ?5," +
          " last_lifted_kg = ?6, fail_streak = ?7 WHERE run_id = ?1 AND exercise_id = ?2",
      )
      .bind(
        runId,
        state.exercise_id,
        state.reps,
        state.start_weight_kg,
        state.weight_kg,
        state.last_lifted_kg,
        state.fail_streak,
      ),
  );
}

/** Deletes the run's planned plans; with from, only those on or after that day. */
export function dropOpenPlansStatement(
  db: Readonly<D1Database>,
  runId: string,
  from: string,
): D1PreparedStatement {
  return db
    .prepare(
      "DELETE FROM plans WHERE program_run_id = ?1 AND status = 'planned' AND planned_on >= ?2",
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
