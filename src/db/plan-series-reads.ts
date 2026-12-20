import { z } from "zod";
import { isoWeekday } from "../domain/dates";
import type { Locale } from "../domain/locale";
import type { SeriesPlan } from "../domain/plan-series";
import type { DateString, Weekday } from "../types";
import { findRun } from "./program-runs";
import { findTemplate } from "./templates";

/** The readonly part of a run the series logic reads. */
export type RunRef = {
  readonly id: string;
  readonly updated_at: string;
  readonly sessions_per_week: number;
  readonly workouts: readonly {
    readonly title: string;
    readonly exercise_ids: readonly string[];
    readonly supersets: readonly (number | null)[];
  }[];
};

export type SeriesSource =
  | {
      readonly kind: "routine";
      readonly id: string;
      readonly title: string;
      readonly weekdays: readonly Weekday[];
      readonly updated_at: string;
    }
  | {
      readonly kind: "program";
      readonly id: string;
      readonly title: string;
      readonly weekdays: readonly Weekday[];
      readonly updated_at: string;
      readonly run: RunRef;
      readonly workoutCount: number;
    };

export async function findSeriesSource(
  db: Readonly<D1Database>,
  input: Readonly<
    { kind: "routine"; template_id: string } | { kind: "program"; program_run_id: string }
  >,
  userId: string,
  today: DateString,
  locale: Locale,
): Promise<SeriesSource | undefined> {
  if (input.kind === "routine") {
    const template = await findTemplate(db, input.template_id, userId, locale);

    return template === undefined
      ? undefined
      : {
          kind: "routine",
          id: template.id,
          title: template.title,
          weekdays: template.weekdays,
          updated_at: template.updated_at,
        };
  }

  const run = await findRun(db, input.program_run_id, userId, today, locale);

  return run === undefined
    ? undefined
    : {
        kind: "program",
        id: run.id,
        title: run.title,
        weekdays: run.weekdays,
        updated_at: run.updated_at,
        run: {
          id: run.id,
          updated_at: run.updated_at,
          sessions_per_week: run.sessions_per_week,
          workouts: run.workouts,
        },
        workoutCount: run.workouts.length,
      };
}

type SeriesPlanRow = z.infer<typeof seriesPlanRowSchema>;

const seriesPlanRowSchema = z.object({
  id: z.string(),
  planned_on: z.string(),
  origin_on: z.string().nullable(),
  origin_weekday: z.literal([1, 2, 3, 4, 5, 6, 7]).nullable(),
  status: z.enum(["planned", "done", "skipped"]),
  updated_at: z.string(),
  started_at: z.string().nullable(),
  edited_at: z.string().nullable(),
  program_session: z.number().nullable(),
  title: z.string(),
});

async function planExerciseIds(
  db: Readonly<D1Database>,
  ids: readonly string[],
): Promise<Map<string, string[]>> {
  const result = await db
    .prepare(
      "SELECT plan_id, exercise_id FROM plan_exercises" +
        " WHERE plan_id IN (SELECT value FROM json_each(?1)) ORDER BY position",
    )
    .bind(JSON.stringify(ids))
    .all();

  const exercises = new Map<string, string[]>();

  for (const raw of result.results) {
    const planId = String(raw["plan_id"]);
    const exerciseId = String(raw["exercise_id"]);
    const list = exercises.get(planId) ?? [];

    list.push(exerciseId);
    exercises.set(planId, list);
  }

  return exercises;
}

/** The source's plans from a date on, with their exercise ids in position order. */
export async function loadSeriesPlans(
  db: Readonly<D1Database>,
  source: SeriesSource,
  from: DateString,
  userId: string,
): Promise<SeriesPlan[]> {
  const result = await db
    .prepare(
      "SELECT p.id, p.planned_on, p.origin_on, p.origin_weekday, p.status, p.updated_at," +
        " p.started_at, p.edited_at, p.program_session, p.title FROM plans p" +
        " WHERE p.user_id = ?1 AND p.planned_on >= ?2 AND (" +
        " (?3 = 'routine' AND EXISTS (SELECT 1 FROM routine_runs rr WHERE rr.plan_id = p.id AND rr.template_id = ?4))" +
        " OR (?3 = 'program' AND p.program_run_id = ?4))" +
        " ORDER BY p.planned_on, p.created_at, p.id",
    )
    .bind(userId, from, source.kind, source.id)
    .all();

  const rows: SeriesPlanRow[] = [];

  for (const raw of result.results) rows.push(seriesPlanRowSchema.parse(raw));

  if (rows.length === 0) return [];

  const exercises = await planExerciseIds(
    db,
    rows.map((row) => row.id),
  );

  return rows.map((row) => ({
    id: row.id,
    planned_on: row.planned_on,
    origin_on: row.origin_on ?? row.planned_on,
    origin_weekday: row.origin_weekday ?? isoWeekday(row.origin_on ?? row.planned_on),
    status: row.status,
    updated_at: row.updated_at,
    started_at: row.started_at,
    edited_at: row.edited_at,
    program_session: row.program_session,
    exercise_ids: exercises.get(row.id) ?? [],
    title: row.title,
  }));
}

/** Days the generator already handled for a source inside a window. */
export async function handledDays(
  db: Readonly<D1Database>,
  source: SeriesSource,
  from: DateString,
  to: DateString,
): Promise<DateString[]> {
  const result =
    source.kind === "routine"
      ? await db
          .prepare(
            "SELECT planned_on FROM routine_runs WHERE template_id = ?1 AND planned_on BETWEEN ?2 AND ?3",
          )
          .bind(source.id, from, to)
          .all()
      : await db
          .prepare(
            "SELECT planned_on FROM program_run_days WHERE run_id = ?1 AND planned_on BETWEEN ?2 AND ?3",
          )
          .bind(source.id, from, to)
          .all();

  const days: DateString[] = [];

  for (const raw of result.results) days.push(String(raw["planned_on"]));

  return days;
}
