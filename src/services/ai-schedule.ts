import { findPlan, planStatements } from "../db/plans";
import { replaceExercises } from "../db/plan-edit";
import { berlinToday, isoWeekEnd } from "../domain/dates";
import type { ToolContext } from "../mcp/tool-kit";
import { planCreateSchema } from "../plan-schemas";
import type { Action, SeriesPreviewAction } from "./ai-schema";
import { preparePlan } from "./plans";
import { calendarDate, planSummary, scopeLabel } from "./ai-card-copy";
import { previewSeries } from "./plan-series";
import type { SeriesPreview } from "./plan-series";

type Schedule = Extract<Action, { kind: "schedule" }>;

type Day = Schedule["days"][number];

export async function prepareDay(ctx: ToolContext, day: Day) {
  const input = planCreateSchema.safeParse({
    title: day.title,
    planned_on: day.date,
    exercises: day.exercises.map((item) => ({
      exercise_id: item.id,
      sets: Array.from({ length: item.sets }, () => ({
        reps: item.reps,
        duration_s: item.seconds,
        weight_kg: item.kg,
        rest_seconds: item.rest,
      })),
    })),
  });

  if (!input.success) return null;
  const result = await preparePlan(ctx.db, input.data, ctx.userId);

  if (!result.ok) return null;

  if (day.exercises.some((item) => (item.reps === undefined) === (item.seconds === undefined)))
    return null;
  const summary = await planSummary(ctx, result.plan);

  return summary === null ? null : { body: input.data, plan: result.plan, summary };
}

type Edit = Extract<Action, { kind: "edit" }>;

export async function replacement(ctx: ToolContext, action: Edit) {
  const old = await findPlan(ctx.db, action.id, ctx.userId, ctx.locale);

  if (
    !old ||
    old.status !== "planned" ||
    old.program_run_id !== null ||
    action.day.date < berlinToday(ctx.clock())
  )
    return null;

  for (const exercise of old.exercises) {
    if (exercise.notes !== null || exercise.superset !== null || exercise.warmup_sets.length > 0)
      return null;
  }

  const draft = await prepareDay(ctx, action.day);

  if (!draft) return null;

  return {
    run: old.updated_at,
    summary: `${scopeLabel("unit", ctx.locale)} · ${calendarDate(old.planned_on, ctx.locale)} · ${old.title} →\n${draft.summary}`,
  };
}

export async function saveEdit(ctx: ToolContext, action: Edit, revision: string) {
  const draft = await prepareDay(ctx, action.day);
  const current = await replacement(ctx, action);

  if (!draft || current?.run !== revision) return false;

  return replaceExercises(ctx.db, action.id, revision, draft.plan);
}

export async function schedule(ctx: ToolContext, action: Schedule) {
  const today = berlinToday(ctx.clock());

  if (
    action.days.some((day) => day.date < today) ||
    new Set(action.days.map((day) => day.date)).size !== action.days.length
  )
    return null;
  const days = await Promise.all(action.days.map((day) => prepareDay(ctx, day)));
  const plans = [];
  const summaries = [];

  for (const day of days) {
    if (!day) return null;
    plans.push(day.plan);
    summaries.push(day.summary);
  }

  return { plans, summary: summaries.join("\n\n") };
}

export async function saveSchedule(ctx: ToolContext, action: Schedule): Promise<boolean> {
  const draft = await schedule(ctx, action);

  if (!draft) return false;
  await ctx.db.batch(draft.plans.flatMap((plan) => planStatements(ctx.db, plan)));

  return true;
}

/**
 * The preview a confirmation card is built from. Refused when the worker does not honor a
 * requested week: a permanent change must never be confirmed as a week change.
 */
export async function seriesPreview(
  ctx: ToolContext,
  input: SeriesPreviewAction,
): Promise<SeriesPreview | null> {
  // week_start is an optional top-level addition to the documented input; a variable keeps
  // this call valid against both the base and the week-aware signature.
  const request = input;

  const result = await previewSeries(
    ctx.db,
    request,
    ctx.userId,
    berlinToday(ctx.clock()),
    ctx.locale,
  );

  if (!result.ok) return null;
  const { preview } = result;

  return honorsWeek(preview, input.week_start) ? preview : null;
}

/** A week request may only touch that ISO week; entries of a permanent preview leave it. */
function honorsWeek(preview: SeriesPreview, weekStart: string | undefined): boolean {
  if (weekStart === undefined) return true;
  const weekEnd = isoWeekEnd(weekStart);
  const inside = (date: string) => date >= weekStart && date <= weekEnd;

  return (
    preview.entries.every((entry) => entry.action === "keep" || inside(entry.to_on)) &&
    preview.creates.every((entry) => inside(entry.planned_on)) &&
    preview.conflicts.every((entry) => inside(entry.target_on))
  );
}
