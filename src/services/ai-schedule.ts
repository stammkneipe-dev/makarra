import { findExercise } from "../db/exercises";
import { localizedExercise } from "../db/exercise-translations";
import { findPlan, planStatements } from "../db/plans";
import { replaceExercises } from "../db/plan-edit";
import { berlinToday } from "../domain/dates";
import type { ToolContext } from "../mcp/tool-kit";
import { planCreateSchema } from "../plan-schemas";
import type { Action } from "./ai-schema";
import { preparePlan } from "./plans";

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

  const lines = await Promise.all(
    day.exercises.map(async (item) => {
      const row = await findExercise(ctx.db, item.id, ctx.userId);

      if (
        !row ||
        row.archived_at !== null ||
        (item.reps === undefined) === (item.seconds === undefined)
      )
        return null;
      const target = item.reps ?? `${item.seconds} s`;
      const weight = item.kg === undefined ? "" : ` · ${item.kg} kg`;

      const localized = await localizedExercise(ctx.db, row, ctx.locale);

      return `${localized.display_name}: ${item.sets} × ${target}${weight} · ⏱ ${item.rest} s`;
    }),
  );

  if (lines.includes(null)) return null;

  return {
    body: input.data,
    plan: result.plan,
    summary: [`${day.date} · ${day.title}`, ...lines].join("\n"),
  };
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

  return { run: old.updated_at, summary: `${old.planned_on} · ${old.title} →\n${draft.summary}` };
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
