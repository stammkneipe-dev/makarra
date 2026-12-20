import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { requestLocale } from "../src/domain/locale";
import { planSeriesPreview } from "../src/domain/plan-series";
import {
  findSeriesSource,
  handledDays,
  loadSeriesPlans,
  seriesApplyStatements,
} from "../src/db/plan-series";
import type { SeriesSource } from "../src/db/plan-series";
import type { SeriesPlan } from "../src/domain/plan-series";
import { createTemplate, NOW, plansOf, sendAt } from "./template-flow";
import { runCron } from "./program-run-flow";
import { datesOf, planOn, startedById } from "./plan-edit-flow";
import { userToken } from "./training-flow";

const NEXT_WEEK = Date.UTC(2026, 11, 9, 12);
const TODAY = "2026-12-02";
const ownerSchema = z.object({ user_id: z.string() });

async function setup(prefix: string) {
  const token = await userToken(prefix);
  const template = await createTemplate(token, { weekdays: [3] });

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

function batchOf(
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

const templateReadSchema = z.object({ weekdays: z.array(z.number()) });

async function weekdaysOf(token: string, templateId: string): Promise<number[]> {
  const response = await sendAt(NOW, token, "GET", "/api/templates/" + templateId);

  return templateReadSchema.parse(await response.json()).weekdays;
}

describe("series apply guard on a start", () => {
  it("rolls the source and the moved plan back", async () => {
    const data = await setup("ps-guard");
    const moving = planOn(data.plans, "2026-12-09");

    await sendAt(NOW, data.token, "POST", "/api/plans/" + String(moving?.id) + "/start", "{}");

    const statements = batchOf(
      data.source,
      data.plans,
      data.handled,
      data.userId,
      new Date(NOW + 1000).toISOString(),
    );

    await expect(env.DB.batch(statements)).rejects.toThrow(/NOT NULL/u);

    const after = await plansOf(data.token);

    expect(datesOf(after)).toEqual(["2026-12-02", "2026-12-09"]);
    expect(startedById(after, moving?.id)).not.toBeNull();
    expect(await weekdaysOf(data.token, data.template.id)).toEqual([3]);
  });
});
