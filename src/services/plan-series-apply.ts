import { addDays } from "../domain/dates";
import type { Locale } from "../domain/locale";
import type { SeriesApplyBody } from "../plan-series-schemas";
import type { Plan, PlanOrigin } from "../types";
import { listPlans } from "../db/plans";
import type { SeriesSource } from "../db/plan-series";
import { findSeriesSource, seriesApplyStatements } from "../db/plan-series";
import { scheduleRun } from "../db/program-schedule";
import { generateRoutinePlans } from "../db/routines";
import { prepareSeries } from "./plan-series-prepare";
import type { Prepared, SeriesApplied, SeriesApplyResult } from "./plan-series-types";

function stalePreview(): SeriesApplyResult {
  return {
    ok: false,
    status: 409,
    body: {
      error: {
        code: "conflict",
        message: "The preview is outdated. Reload and preview again.",
        details: { reason: "stale_preview" },
      },
    },
  };
}

function seriesConflict(id: string | undefined): SeriesApplyResult {
  return {
    ok: false,
    status: 409,
    body: {
      error: {
        code: "conflict",
        message: "The preview found conflicts. Resolve them first.",
        details:
          id === undefined ? { reason: "series_conflict" } : { id, reason: "series_conflict" },
      },
    },
  };
}

async function write(
  db: Readonly<D1Database>,
  prepared: Prepared,
  input: Readonly<SeriesApplyBody>,
  userId: string,
  nowIso: string,
): Promise<SeriesApplyResult | undefined> {
  const changeBody = input.change;

  const sourcePlan =
    changeBody.kind === "exercises"
      ? prepared.plans.find((plan) => plan.id === changeBody.plan_id)
      : undefined;

  try {
    await db.batch(
      seriesApplyStatements(db, {
        source: prepared.source,
        preview: prepared.preview,
        change: prepared.change,
        preparedExercises: prepared.preparedExercises,
        plans: prepared.plans,
        sourcePlan,
        userId,
        nowIso,
        weekOnly: input.week_start !== undefined,
      }),
    );
  } catch (error) {
    console.error("series apply guard failed", error);

    return stalePreview();
  }

  return undefined;
}

/** After a permanent change: the normal generator fills new slots and renumbers runs. */
async function replan(
  db: Readonly<D1Database>,
  source: SeriesSource,
  userId: string,
  today: string,
  nowIso: string,
  locale: Locale,
): Promise<void> {
  try {
    if (source.kind === "routine") await generateRoutinePlans(db, userId, today, nowIso, locale);
    else await scheduleRun(db, userId, source.id, today, nowIso, locale);
  } catch (error) {
    console.error("series re-planning failed", error);
  }
}

type PlanView = {
  readonly id: string;
  readonly planned_on: string;
  readonly status: "planned" | "done" | "skipped";
};

type OriginView = { readonly origin: PlanOrigin };

function belongs(
  plan: OriginView,
  source: Readonly<{ kind: "routine" | "program"; id: string }>,
): boolean {
  if (source.kind === "routine")
    return plan.origin.kind === "routine" && plan.origin.template_id === source.id;

  return plan.origin.kind === "program" && plan.origin.program_run_id === source.id;
}

async function relatedPlans(
  db: Readonly<D1Database>,
  source: Readonly<{ kind: "routine" | "program"; id: string }>,
  userId: string,
  from: string,
  locale: Locale,
): Promise<Plan[]> {
  const plans = await listPlans(db, userId, from, addDays(from, 6), locale);
  const related: Plan[] = [];

  for (const plan of plans) if (belongs(plan, source)) related.push(plan);

  return related;
}

function createdOf(
  plans: readonly PlanView[],
  before: readonly string[],
): { readonly plan_id: string; readonly planned_on: string }[] {
  const created: { plan_id: string; planned_on: string }[] = [];

  for (const plan of plans)
    if (!before.includes(plan.id) && plan.status === "planned")
      created.push({ plan_id: plan.id, planned_on: plan.planned_on });

  return created;
}

function appliedView(
  prepared: Prepared,
  input: Readonly<SeriesApplyBody>,
  sourceUpdatedAt: string,
): Omit<SeriesApplied, "plans" | "created"> {
  const entries = prepared.preview.entries;

  return {
    source: prepared.preview.source,
    change: input.change,
    revision: input.revision,
    moved: entries
      .filter((entry) => entry.action === "move")
      .map((entry) => ({ plan_id: entry.plan_id, from_on: entry.from_on, to_on: entry.to_on })),
    edited: entries
      .filter((entry) => entry.action === "edit")
      .map((entry) => ({ plan_id: entry.plan_id })),
    skipped: entries
      .filter((entry) => entry.action === "skip")
      .map((entry) => ({ plan_id: entry.plan_id })),
    kept: entries
      .filter((entry) => entry.action === "keep")
      .map((entry) => ({ plan_id: entry.plan_id, reason: entry.reason })),
    source_updated_at: sourceUpdatedAt,
  };
}

/**
 * Applies a previewed series change in one guarded batch, then re-plans. The revision is
 * recomputed first; a mismatch or a conflict writes nothing.
 */
export async function applySeries(
  db: Readonly<D1Database>,
  input: Readonly<SeriesApplyBody>,
  userId: string,
  today: string,
  nowIso: string,
  locale: Locale,
): Promise<SeriesApplyResult> {
  const result = await prepareSeries(db, input, userId, today, locale);

  if (!result.ok) return result;

  const { prepared } = result;

  if (prepared.preview.revision !== input.revision) return stalePreview();

  if (prepared.preview.conflicts.length > 0)
    return seriesConflict(prepared.preview.conflicts[0]?.plan_id);

  const failed = await write(db, prepared, input, userId, nowIso);

  if (failed !== undefined) return failed;

  const weekOnly = input.week_start !== undefined;

  if (!weekOnly) await replan(db, prepared.source, userId, today, nowIso, locale);

  const afterSource = await findSeriesSource(db, input.source, userId, today, locale);
  const windowFrom = input.week_start ?? today;
  const plans = await relatedPlans(db, prepared.source, userId, windowFrom, locale);
  const before = prepared.plans.map((plan) => plan.id);

  return {
    ok: true,
    applied: {
      ...appliedView(prepared, input, afterSource?.updated_at ?? ""),
      created: createdOf(plans, before),
      plans,
    },
  };
}
