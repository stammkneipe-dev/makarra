import type { z } from "zod";
import type { Locale } from "../domain/locale";
import {
  templateExerciseRowSchema,
  templateRowSchema,
  templateSetRowSchema,
} from "../template-schemas";
import type { Template, TemplateExercise, TemplateSet, TemplateWeights, Weekday } from "../types";
import { splitSets } from "../domain/warmups";
import type { NewPlanExercise } from "./plans";
import { targetSetStatements } from "./target-sets";
import { displayNameColumn, displayNameJoin } from "./exercise-display";

type TemplateRow = z.infer<typeof templateRowSchema>;

/** A template exercise holds the same checked target sets as a plan exercise. */
export type NewTemplateExercise = NewPlanExercise;

export interface TemplateFields {
  readonly title: string;
  readonly notes: string | null;
  readonly weekdays: readonly Weekday[];
  readonly weights: TemplateWeights;
  readonly paused: boolean;
}

export interface NewTemplate extends TemplateFields {
  readonly id: string;
  readonly userId: string;
  readonly clientRequestId: string | null;
  readonly exercises: readonly NewTemplateExercise[];
  readonly nowIso: string;
}

const TEMPLATE_SELECT =
  "SELECT id, client_request_id, title, notes, weekdays, weights, paused, created_at," +
  " updated_at FROM templates";

function groupTemplateSets(rows: readonly unknown[]): Map<string, TemplateSet[]> {
  const setsByExercise = new Map<string, TemplateSet[]>();

  for (const raw of rows) {
    const row = templateSetRowSchema.parse(raw);
    const list = setsByExercise.get(row.template_exercise_id) ?? [];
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
    setsByExercise.set(row.template_exercise_id, list);
  }

  return setsByExercise;
}

async function loadTemplateExercises(
  db: Readonly<D1Database>,
  templateIds: readonly string[],
  locale: Locale,
): Promise<Map<string, TemplateExercise[]>> {
  const ids = JSON.stringify(templateIds);

  const [exerciseResult, setResult] = await Promise.all([
    db
      .prepare(
        "SELECT te.id, te.template_id, te.exercise_id, te.position, te.notes, te.superset, e.name AS exercise_name," +
          " e.name_de AS exercise_name_de," +
          displayNameColumn(2) +
          ", e.measure AS exercise_measure FROM template_exercises te JOIN exercises e ON e.id = te.exercise_id" +
          displayNameJoin(2) +
          " WHERE te.template_id IN (SELECT value FROM json_each(?1)) ORDER BY te.position",
      )
      .bind(ids, locale)
      .all(),
    db
      .prepare(
        "SELECT ts.id, ts.template_exercise_id, ts.set_number, ts.reps, ts.weight_kg, ts.rest_seconds," +
          " ts.duration_s, ts.distance_m, ts.level, ts.warmup FROM template_sets ts JOIN template_exercises te ON te.id = ts.template_exercise_id" +
          " WHERE te.template_id IN (SELECT value FROM json_each(?1)) ORDER BY ts.set_number",
      )
      .bind(ids)
      .all(),
  ]);

  const setsByExercise = groupTemplateSets(setResult.results);

  const byTemplate = new Map<string, TemplateExercise[]>();

  for (const raw of exerciseResult.results) {
    const { template_id: templateId, ...row } = templateExerciseRowSchema.parse(raw);
    const list = byTemplate.get(templateId) ?? [];
    list.push({ ...row, ...splitSets(setsByExercise.get(row.id) ?? []) });
    byTemplate.set(templateId, list);
  }

  return byTemplate;
}

/** Templates matching the WHERE clause, oldest first, each with its exercises and sets. */
export async function templatesWhere(
  db: Readonly<D1Database>,
  where: string,
  values: readonly string[],
  locale: Locale,
): Promise<Template[]> {
  const result = await db
    .prepare(TEMPLATE_SELECT + " WHERE " + where + " ORDER BY created_at, id")
    .bind(...values)
    .all();

  const rows: TemplateRow[] = [];

  for (const raw of result.results) rows.push(templateRowSchema.parse(raw));

  const ids: string[] = [];

  for (const row of rows) ids.push(row.id);

  const exercises =
    ids.length === 0
      ? new Map<string, TemplateExercise[]>()
      : await loadTemplateExercises(db, ids, locale);

  const templates: Template[] = [];

  for (const row of rows)
    templates.push(Object.assign(row, { exercises: exercises.get(row.id) ?? [] }));

  return templates;
}

export function listTemplates(
  db: Readonly<D1Database>,
  userId: string,
  locale: Locale,
): Promise<Template[]> {
  return templatesWhere(db, "user_id = ?1", [userId], locale);
}

export async function findTemplate(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale,
): Promise<Template | undefined> {
  const [template] = await templatesWhere(db, "user_id = ?1 AND id = ?2", [userId, id], locale);

  return template;
}

export async function findTemplateByRequest(
  db: Readonly<D1Database>,
  clientRequestId: string,
  userId: string,
  locale: Locale,
): Promise<Template | undefined> {
  const [template] = await templatesWhere(
    db,
    "user_id = ?1 AND client_request_id = ?2",
    [userId, clientRequestId],
    locale,
  );

  return template;
}

export function templateExerciseStatements(
  db: Readonly<D1Database>,
  templateId: string,
  exercises: readonly NewTemplateExercise[],
): D1PreparedStatement[] {
  return exercises.flatMap((exercise, index) => {
    const exerciseRowId = crypto.randomUUID();

    return [
      db
        .prepare(
          "INSERT INTO template_exercises (id, template_id, exercise_id, position, notes, superset)" +
            " VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
        )
        .bind(
          exerciseRowId,
          templateId,
          exercise.exercise_id,
          index + 1,
          exercise.notes ?? null,
          exercise.superset ?? null,
        ),
      ...targetSetStatements(
        db,
        { table: "template_sets", parent: "template_exercise_id" },
        exerciseRowId,
        exercise,
      ),
    ];
  });
}

/** One batch, so the template, its exercises, and its sets land together or not at all. */
export async function insertTemplate(
  db: Readonly<D1Database>,
  template: Readonly<NewTemplate>,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        "INSERT INTO templates (id, user_id, client_request_id, title, notes, weekdays, weights," +
          " paused, created_at, updated_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?9)",
      )
      .bind(
        template.id,
        template.userId,
        template.clientRequestId,
        template.title,
        template.notes,
        JSON.stringify(template.weekdays),
        template.weights,
        template.paused ? 1 : 0,
        template.nowIso,
      ),
    ...templateExerciseStatements(db, template.id, template.exercises),
  ]);
}

/** Updates the fields; a given exercise list replaces the old one in the same batch. */
export async function updateTemplate(
  db: Readonly<D1Database>,
  id: string,
  fields: Readonly<TemplateFields>,
  exercises: readonly NewTemplateExercise[] | undefined,
  nowIso: string,
): Promise<void> {
  const update = db
    .prepare(
      "UPDATE templates SET title = ?2, notes = ?3, weekdays = ?4, weights = ?5, paused = ?6," +
        " updated_at = ?7 WHERE id = ?1",
    )
    .bind(
      id,
      fields.title,
      fields.notes,
      JSON.stringify(fields.weekdays),
      fields.weights,
      fields.paused ? 1 : 0,
      nowIso,
    );

  const replace =
    exercises === undefined
      ? []
      : [
          db.prepare("DELETE FROM template_exercises WHERE template_id = ?1").bind(id),
          ...templateExerciseStatements(db, id, exercises),
        ];

  await db.batch([update, ...replace]);
}

export async function deleteTemplate(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db.prepare("DELETE FROM templates WHERE id = ?1 AND user_id = ?2").bind(id, userId).run();
}

export async function exerciseInTemplate(
  db: Readonly<D1Database>,
  exerciseId: string,
): Promise<boolean> {
  const raw = await db
    .prepare("SELECT 1 AS used FROM template_exercises WHERE exercise_id = ?1 LIMIT 1")
    .bind(exerciseId)
    .first();

  return raw !== null;
}
