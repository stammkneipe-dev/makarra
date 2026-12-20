import { addDays, isoWeekStart, isoWeekday } from "../domain/dates";
import type { Locale } from "../domain/locale";
import type { SeriesPreview } from "../domain/plan-series";
import { planSeriesPreview } from "../domain/plan-series";
import { validationError } from "../http";
import type { SeriesPlan } from "../domain/plan-series";
import type { SeriesSource } from "../db/plan-series";
import { findSeriesSource, handledDays, loadSeriesPlans } from "../db/plan-series";
import { prepareExercises } from "./plans";
import type { Prepared, PreparedChange, SeriesFailure } from "./plan-series-types";
import type { SeriesPreviewBody } from "../plan-series-schemas";
import type { ErrorBody, Weekday } from "../types";
import { notFound } from "./training";

function startedConflict(id: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "The unit was started on another device. Reload it.",
      details: { id, reason: "started" },
    },
  };
}

type PreparedResult = { readonly ok: true; readonly prepared: Prepared } | SeriesFailure;

function weekRefusal(weekStart: string, today: string): SeriesFailure | undefined {
  const monday = isoWeekStart(today);

  if (isoWeekday(weekStart) !== 1)
    return {
      ok: false,
      status: 400,
      body: validationError("week_start must be a Monday.", [
        { path: "week_start", message: "Use an ISO Monday, for example 2026-12-14." },
      ]),
    };

  if (weekStart < monday)
    return {
      ok: false,
      status: 400,
      body: validationError("week_start is in the past.", [
        { path: "week_start", message: "The current Berlin week starts on " + monday + "." },
      ]),
    };

  return undefined;
}

async function sourceOf(
  db: Readonly<D1Database>,
  input: Readonly<SeriesPreviewBody>,
  userId: string,
  today: string,
  locale: Locale,
): Promise<{ readonly ok: true; readonly source: SeriesSource } | SeriesFailure> {
  const source = await findSeriesSource(db, input.source, userId, today, locale);

  if (source === undefined)
    return {
      ok: false,
      status: 404,
      body: notFound(input.source.kind === "routine" ? "template" : "run"),
    };

  if (input.week_start !== undefined) {
    const refused = weekRefusal(input.week_start, today);

    if (refused !== undefined) return refused;
  }

  return { ok: true, source };
}

function weekdayChange(
  source: SeriesSource,
  weekdays: readonly Weekday[],
): PreparedChange | SeriesFailure {
  if (source.kind === "program" && weekdays.length !== source.run.sessions_per_week)
    return {
      ok: false,
      status: 400,
      body: validationError("The program keeps its sessions per week.", [
        {
          path: "weekdays",
          message: "Expected " + String(source.run.sessions_per_week) + " weekdays.",
        },
      ]),
    };

  return { change: { kind: "weekdays", weekdays }, preparedExercises: undefined };
}

async function exerciseChange(
  db: Readonly<D1Database>,
  plans: readonly SeriesPlan[],
  change: Extract<SeriesPreviewBody["change"], { kind: "exercises" }>,
  userId: string,
): Promise<PreparedChange | SeriesFailure> {
  const plan = plans.find((candidate) => candidate.id === change.plan_id);

  if (plan === undefined) return { ok: false, status: 404, body: notFound("plan") };

  if (plan.started_at !== null) return { ok: false, status: 409, body: startedConflict(plan.id) };

  const prepared = await prepareExercises(db, change.exercises, userId);

  if (!prepared.ok) return { ok: false, status: prepared.status, body: prepared.body };

  return {
    change: {
      kind: "exercises",
      plan_id: change.plan_id,
      exercise_ids: prepared.exercises.map((exercise) => exercise.exercise_id),
    },
    preparedExercises: prepared.exercises,
  };
}

function skipRefusal(
  plans: readonly { readonly id: string; readonly started_at: string | null }[],
  ids: readonly string[],
): SeriesFailure | undefined {
  for (const id of ids) {
    const plan = plans.find((candidate) => candidate.id === id);

    if (plan === undefined)
      return {
        ok: false,
        status: 400,
        body: validationError("Unknown skip plan.", [{ path: "skip_plan_ids", message: id }]),
      };

    if (plan.started_at !== null) return { ok: false, status: 409, body: startedConflict(plan.id) };
  }

  return undefined;
}

async function buildPreview(
  db: Readonly<D1Database>,
  input: Readonly<SeriesPreviewBody>,
  source: SeriesSource,
  plans: readonly SeriesPlan[],
  changed: Readonly<PreparedChange>,
  today: string,
): Promise<SeriesPreview> {
  const from = input.week_start ?? today;
  const handled = await handledDays(db, source, from, addDays(from, 6));

  const scopeKey =
    input.change.kind === "weekdays"
      ? JSON.stringify(input.change.weekdays)
      : JSON.stringify(changed.preparedExercises ?? []);

  return planSeriesPreview({
    today,
    weekStart: input.week_start ?? null,
    skipPlanIds: input.skip_plan_ids ?? [],
    source: { kind: source.kind, id: source.id, title: source.title },
    change: changed.change,
    oldWeekdays: source.weekdays,
    plans,
    handled,
    workoutCount: source.kind === "program" ? source.workoutCount : 0,
    scopeKey,
  });
}

/** Reads source and plans, validates the change and builds the pure preview. No writes. */
export async function prepareSeries(
  db: Readonly<D1Database>,
  input: Readonly<SeriesPreviewBody>,
  userId: string,
  today: string,
  locale: Locale,
): Promise<PreparedResult> {
  const loaded = await sourceOf(db, input, userId, today, locale);

  if (!loaded.ok) return loaded;

  const { source } = loaded;
  const plans = await loadSeriesPlans(db, source, input.week_start ?? today, userId);

  const changed =
    input.change.kind === "weekdays"
      ? weekdayChange(source, input.change.weekdays)
      : await exerciseChange(db, plans, input.change, userId);

  if ("ok" in changed) return changed;

  const refused = skipRefusal(plans, input.skip_plan_ids ?? []);

  if (refused !== undefined) return refused;

  const preview = await buildPreview(db, input, source, plans, changed, today);

  return {
    ok: true,
    prepared: {
      source,
      plans,
      preview,
      preparedExercises: changed.preparedExercises,
      change: input.change,
    },
  };
}
