import { findPlan, planStatements } from "../db/plans";
import { berlinToday } from "../domain/dates";
import type { ToolContext } from "../mcp/tool-kit";
import { planCreateSchema } from "../plan-schemas";
import type { Action, SeriesPreviewAction } from "./ai-schema";
import { preparePlan } from "./plans";
import { calendarDate, planSummary, scopeLabel } from "./ai-card-copy";
import { previewSeries } from "./plan-series";
import type { SeriesPreviewView } from "./plan-series";

type Schedule = Extract<Action, { kind: "schedule" }>;

type Day = Schedule["days"][number];

/** The exercises of one coach day in the create shape plan create and PATCH share. */
export function dayExercises(day: Day) {
  return day.exercises.map((item) => ({
    exercise_id: item.id,
    sets: Array.from({ length: item.sets }, () => ({
      reps: item.reps,
      duration_s: item.seconds,
      weight_kg: item.kg,
      rest_seconds: item.rest,
    })),
  }));
}

export async function prepareDay(ctx: ToolContext, day: Day) {
  const input = planCreateSchema.safeParse({
    title: day.title,
    planned_on: day.date,
    exercises: dayExercises(day),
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

/** The card summary of a single-unit edit; null when the unit cannot be edited. */
export async function replacement(ctx: ToolContext, action: Edit) {
  const old = await findPlan(ctx.db, action.id, ctx.userId, ctx.locale);
  const today = berlinToday(ctx.clock());

  if (!old || old.status !== "planned" || old.started_at !== null || action.day.date < today)
    return null;

  const draft = await prepareDay(ctx, action.day);

  if (!draft) return null;

  return {
    run: old.updated_at,
    summary: `${scopeLabel("unit", ctx.locale)} · ${calendarDate(old.planned_on, ctx.locale)} · ${old.title} →\n${draft.summary}`,
  };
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
 * The preview a confirmation card is built from. Refused when the worker does not echo the exact
 * scope that was proposed: a permanent change must never be confirmed as a week change.
 */
export async function seriesPreview(
  ctx: ToolContext,
  input: SeriesPreviewAction,
): Promise<SeriesPreviewView | null> {
  const result = await previewSeries(
    ctx.db,
    input,
    ctx.userId,
    berlinToday(ctx.clock()),
    ctx.locale,
  );

  if (!result.ok) return null;

  return honorsScope(result.preview, input) ? result.preview : null;
}

/** The preview must echo week_start and every deliberately skipped plan, in order. */
function honorsScope(preview: SeriesPreviewView, input: SeriesPreviewAction): boolean {
  if (preview.week_start !== (input.week_start ?? null)) return false;
  const skip = input.skip_plan_ids ?? [];

  return (
    preview.skip_plan_ids.length === skip.length &&
    skip.every((id, index) => preview.skip_plan_ids[index] === id)
  );
}
