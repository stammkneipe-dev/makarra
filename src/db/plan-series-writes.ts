import { addDays, isoWeekStart, isoWeekday } from "../domain/dates";
import type { SeriesPlan, SeriesPreview } from "../domain/plan-series";
import type { SeriesChangeBody } from "../plan-series-schemas";
import type { DateString } from "../types";
import { guardStatements } from "./plan-edits";
import type { NewPlanExercise } from "./plans";
import { exerciseStatements } from "./plans";
import type { SeriesSource } from "./plan-series-reads";
import { programExerciseStatements } from "./program-exercise-writes";
import { templateExerciseStatements } from "./templates";

export type SeriesApplyData = {
  readonly source: SeriesSource;
  readonly preview: SeriesPreview;
  readonly change: SeriesChangeBody;
  readonly preparedExercises: readonly Readonly<NewPlanExercise>[] | undefined;
  /** The plans the preview was computed from, for their revisions. */
  readonly plans: readonly SeriesPlan[];
  /** The unit whose exercises were edited, for program workout positions. */
  readonly sourcePlan: SeriesPlan | undefined;
  readonly userId: string;
  readonly nowIso: string;
  readonly weekOnly: boolean;
};

function handledInsert(
  db: Readonly<D1Database>,
  source: SeriesSource,
  day: DateString,
  planId: string | null,
): D1PreparedStatement {
  return source.kind === "routine"
    ? db
        .prepare(
          "INSERT OR IGNORE INTO routine_runs (template_id, planned_on, plan_id) VALUES (?1, ?2, ?3)",
        )
        .bind(source.id, day, planId)
    : db
        .prepare(
          "INSERT OR IGNORE INTO program_run_days (run_id, planned_on, plan_id) VALUES (?1, ?2, ?3)",
        )
        .bind(source.id, day, planId);
}

function moveUpdate(
  db: Readonly<D1Database>,
  entry: Readonly<SeriesPreview["entries"][number]>,
  revision: string,
  nowIso: string,
  weekOnly: boolean,
): D1PreparedStatement {
  if (weekOnly)
    return db
      .prepare(
        "UPDATE plans SET planned_on = ?3, updated_at = ?4 WHERE id = ?1 AND updated_at = ?2" +
          " AND status = 'planned' AND started_at IS NULL AND edited_at IS NULL",
      )
      .bind(entry.plan_id, revision, entry.to_on, nowIso);

  return db
    .prepare(
      "UPDATE plans SET planned_on = ?3, origin_on = ?3, origin_weekday = ?5, updated_at = ?4" +
        " WHERE id = ?1 AND updated_at = ?2 AND status = 'planned' AND started_at IS NULL" +
        " AND edited_at IS NULL",
    )
    .bind(entry.plan_id, revision, entry.to_on, nowIso, entry.to_weekday);
}

/** Settle the current week when the series changed: it keeps its units, no extra one appears. */
function settleStatements(
  db: Readonly<D1Database>,
  source: SeriesSource,
  preview: Readonly<SeriesPreview>,
  settleCurrentWeek: boolean,
): D1PreparedStatement[] {
  if (!settleCurrentWeek) return [];

  return currentWeekTargets(preview).map((day) => handledInsert(db, source, day, null));
}

function planMoveStatements(
  db: Readonly<D1Database>,
  source: SeriesSource,
  preview: Readonly<SeriesPreview>,
  plans: readonly SeriesPlan[],
  nowIso: string,
  weekOnly: boolean,
  settleCurrentWeek: boolean,
): D1PreparedStatement[] {
  const moves = preview.entries.filter((entry) => entry.action === "move");

  return [
    ...settleStatements(db, source, preview, settleCurrentWeek),
    ...moves.flatMap((entry) => [
      moveUpdate(db, entry, planRevision(plans, entry.plan_id), nowIso, weekOnly),
      handledInsert(db, source, entry.to_on, entry.plan_id),
    ]),
  ];
}

/** New weekday dates of the current week from today on; the week keeps its existing units. */
function currentWeekTargets(preview: Readonly<SeriesPreview>): DateString[] {
  if (preview.change.kind !== "weekdays") return [];

  const monday = isoWeekStart(preview.today);
  const days: DateString[] = [];

  for (let offset = 0; offset < 7; offset += 1) {
    const day = addDays(monday, offset);

    if (day >= preview.today && preview.change.weekdays.includes(isoWeekday(day))) days.push(day);
  }

  return days;
}

/** updated_at of a considered plan, by id. */
function planRevision(plans: readonly SeriesPlan[], planId: string): string {
  return plans.find((plan) => plan.id === planId)?.updated_at ?? "";
}

function skipStatements(
  db: Readonly<D1Database>,
  preview: Readonly<SeriesPreview>,
  plans: readonly SeriesPlan[],
  nowIso: string,
): D1PreparedStatement[] {
  return preview.entries
    .filter((entry) => entry.action === "skip")
    .map((entry) =>
      db
        .prepare(
          "UPDATE plans SET status = 'skipped', updated_at = ?3 WHERE id = ?1 AND updated_at = ?2" +
            " AND status = 'planned' AND started_at IS NULL",
        )
        .bind(entry.plan_id, planRevision(plans, entry.plan_id), nowIso),
    );
}

function exercisePlanStatements(
  db: Readonly<D1Database>,
  preview: Readonly<SeriesPreview>,
  plans: readonly SeriesPlan[],
  exercises: readonly NewPlanExercise[],
  nowIso: string,
): D1PreparedStatement[] {
  const edits = preview.entries.filter((entry) => entry.action === "edit");

  const statements: D1PreparedStatement[] = [];

  for (const entry of edits) {
    statements.push(
      db
        .prepare(
          "UPDATE plans SET updated_at = ?3, edited_at = ?3 WHERE id = ?1 AND updated_at = ?2" +
            " AND status = 'planned' AND started_at IS NULL AND edited_at IS NULL",
        )
        .bind(entry.plan_id, planRevision(plans, entry.plan_id), nowIso),
      db.prepare("DELETE FROM plan_exercises WHERE plan_id = ?1").bind(entry.plan_id),
      ...exerciseStatements(db, entry.plan_id, exercises),
    );
  }

  return statements;
}

function sourceStatements(db: Readonly<D1Database>, data: SeriesApplyData): D1PreparedStatement[] {
  const { source, change, nowIso, weekOnly, userId } = data;

  if (source.kind === "routine") {
    const weekdays =
      change.kind === "weekdays" && !weekOnly
        ? [
            db
              .prepare(
                "UPDATE templates SET weekdays = ?2, updated_at = ?3 WHERE id = ?1 AND user_id = ?4 AND updated_at = ?5",
              )
              .bind(source.id, JSON.stringify(change.weekdays), nowIso, userId, source.updated_at),
          ]
        : [];

    const exercises =
      change.kind === "exercises" && !weekOnly && data.preparedExercises !== undefined
        ? [
            db
              .prepare("UPDATE templates SET updated_at = ?2 WHERE id = ?1 AND updated_at = ?3")
              .bind(source.id, nowIso, source.updated_at),
            db.prepare("DELETE FROM template_exercises WHERE template_id = ?1").bind(source.id),
            ...templateExerciseStatements(db, source.id, data.preparedExercises),
          ]
        : [];

    return [...weekdays, ...exercises];
  }

  const weekdays =
    change.kind === "weekdays" && !weekOnly
      ? [
          db
            .prepare(
              "UPDATE program_runs SET weekdays = ?2, updated_at = ?3 WHERE id = ?1 AND updated_at = ?4",
            )
            .bind(source.id, JSON.stringify(change.weekdays), nowIso, source.updated_at),
        ]
      : [];

  return [
    ...weekdays,
    ...(change.kind === "exercises" && !weekOnly
      ? programExerciseStatements(db, source, data.sourcePlan, data.preparedExercises ?? [], nowIso)
      : []),
  ];
}

/** One batch: source, moves, skips, exercise replacements, and a guard that rolls it all back. */
export function seriesApplyStatements(
  db: Readonly<D1Database>,
  data: SeriesApplyData,
): D1PreparedStatement[] {
  const { source, preview, nowIso, weekOnly } = data;
  const moves = preview.entries.filter((entry) => entry.action === "move");
  const skips = preview.entries.filter((entry) => entry.action === "skip");
  const guard = crypto.randomUUID();
  const sourceTable = source.kind === "routine" ? "templates" : "program_runs";
  const expectedSource = weekOnly ? source.updated_at : nowIso;

  const weekStart = isoWeekStart(preview.today);

  const hasCurrentWeek = preview.entries.some(
    (entry) =>
      entry.action !== "skip" &&
      entry.from_on >= weekStart &&
      entry.from_on <= addDays(weekStart, 6),
  );

  const settleCurrentWeek = !weekOnly && data.change.kind === "weekdays" && hasCurrentWeek;

  const condition =
    "(SELECT updated_at FROM " +
    sourceTable +
    " WHERE id = ?2) = ?3" +
    " AND (SELECT count(*) FROM plans WHERE id IN (SELECT value FROM json_each(?4)) AND updated_at = ?5) = ?6" +
    " AND (SELECT count(*) FROM plans WHERE id IN (SELECT value FROM json_each(?7)) AND updated_at = ?5 AND status = 'skipped') = ?8";

  return [
    ...sourceStatements(db, data),
    ...planMoveStatements(db, source, preview, data.plans, nowIso, weekOnly, settleCurrentWeek),
    ...skipStatements(db, preview, data.plans, nowIso),
    ...(data.change.kind === "exercises" && data.preparedExercises !== undefined
      ? exercisePlanStatements(db, preview, data.plans, data.preparedExercises, nowIso)
      : []),
    ...guardStatements(db, guard, condition, [
      source.id,
      expectedSource,
      JSON.stringify(moves.map((entry) => entry.plan_id)),
      nowIso,
      moves.length,
      JSON.stringify(skips.map((entry) => entry.plan_id)),
      skips.length,
    ]),
  ];
}
