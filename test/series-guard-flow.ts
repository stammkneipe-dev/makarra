import { env } from "cloudflare:workers";
import { z } from "zod";

import { requestLocale } from "../src/domain/locale";
import { planSeriesPreview } from "../src/domain/plan-series";
import type { SeriesPlan } from "../src/domain/plan-series";
import {
  findSeriesSource,
  handledDays,
  loadSeriesPlans,
  seriesApplyStatements,
  type SeriesSource,
} from "../src/db/plan-series";
import { prepareExercises } from "../src/services/plans";
import { createTemplate, NOW, sendAt } from "./template-flow";
import { runCron } from "./program-run-flow";
import { userToken } from "./training-flow";

export const TODAY = "2026-12-02";

const NEXT_WEEK = Date.UTC(2026, 11, 9, 12);
const ownerSchema = z.object({ user_id: z.string() });
const templateReadSchema = z.object({ weekdays: z.array(z.number()) });

async function sourceOf(templateId: string, userId: string): Promise<SeriesSource> {
  const source = await findSeriesSource(
    env.DB,
    { kind: "routine", template_id: templateId },
    userId,
    TODAY,
    requestLocale(),
  );

  if (source === undefined) throw new Error("source missing");

  return source;
}

export async function setup(prefix: string, weekdays: readonly number[] = [3]) {
  const token = await userToken(prefix);
  const template = await createTemplate(token, { weekdays });

  await runCron(NEXT_WEEK);

  const raw = await env.DB.prepare("SELECT user_id FROM templates WHERE id = ?1")
    .bind(template.id)
    .first();

  const userId = ownerSchema.parse(raw).user_id;
  const source = await sourceOf(template.id, userId);
  const plans = await loadSeriesPlans(env.DB, source, TODAY, userId);
  const handled = await handledDays(env.DB, source, TODAY, "2026-12-08");

  return { token, template, userId, source, plans, handled };
}

export function weekdayBatch(
  source: SeriesSource,
  plans: readonly SeriesPlan[],
  handled: readonly string[],
  userId: string,
  nowIso: string,
): D1PreparedStatement[] {
  const change = { kind: "weekdays", weekdays: [4] } as const;

  const preview = planSeriesPreview({
    today: TODAY,
    weekStart: null,
    skipPlanIds: [],
    source: { kind: "routine", id: source.id, title: source.title },
    change,
    oldWeekdays: [3],
    plans,
    handled,
    workoutCount: 0,
    scopeKey: JSON.stringify(change.weekdays),
  });

  return seriesApplyStatements(env.DB, {
    source,
    preview,
    change,
    preparedExercises: undefined,
    plans,
    sourcePlan: undefined,
    userId,
    nowIso,
    weekOnly: false,
  });
}

export async function exerciseBatch(
  source: SeriesSource,
  plans: readonly SeriesPlan[],
  handled: readonly string[],
  userId: string,
  nowIso: string,
): Promise<D1PreparedStatement[]> {
  const sourcePlan = plans.find((plan) => plan.planned_on === TODAY);
  const newExercise = "barbell-deadlift";
  const exercises = [{ exercise_id: newExercise, sets: [{ reps: 6, weight_kg: 20 }] }];
  const prepared = await prepareExercises(env.DB, exercises, userId);

  if (!prepared.ok) throw new Error("exercise refused");

  const change = { kind: "exercises", plan_id: String(sourcePlan?.id), exercises } as const;

  const preview = planSeriesPreview({
    today: TODAY,
    weekStart: null,
    skipPlanIds: [],
    source: { kind: "routine", id: source.id, title: source.title },
    change: {
      kind: "exercises",
      plan_id: change.plan_id,
      exercise_ids: prepared.exercises.map((exercise) => exercise.exercise_id),
    },
    oldWeekdays: [3, 5],
    plans,
    handled,
    workoutCount: 0,
    scopeKey: JSON.stringify(prepared.exercises),
  });

  return seriesApplyStatements(env.DB, {
    source,
    preview,
    change,
    preparedExercises: prepared.exercises,
    plans,
    sourcePlan: undefined,
    userId,
    nowIso,
    weekOnly: false,
  });
}

export async function weekdaysOf(token: string, templateId: string): Promise<number[]> {
  const response = await sendAt(NOW, token, "GET", "/api/templates/" + templateId);

  return templateReadSchema.parse(await response.json()).weekdays;
}
